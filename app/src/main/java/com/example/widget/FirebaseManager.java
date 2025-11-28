package com.example.widget;

import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.messaging.FirebaseMessaging;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.util.Log;
import android.widget.Toast;
import java.util.HashMap;
import java.util.Map;

public class FirebaseManager {
    private static final String TAG = "FirebaseManager";
    private static FirebaseManager instance;
    private FirebaseFirestore db;
    private Context context;
    private ListenerRegistration connectionRequestListener;
    private ListenerRegistration connectionStatusListener;

    public static FirebaseManager getInstance(Context context) {
        if (instance == null) {
            instance = new FirebaseManager(context);
        }
        return instance;
    }

    private FirebaseManager(Context context) {
        this.context = context.getApplicationContext();

        try {
            // Initialize Firebase
            db = FirebaseFirestore.getInstance();

            // Configure Firestore settings
            FirebaseFirestoreSettings settings = new FirebaseFirestoreSettings.Builder()
                    .setPersistenceEnabled(true)
                    .build();
            db.setFirestoreSettings(settings);

            Log.d(TAG, "Firebase initialized successfully");

        } catch (Exception e) {
            Log.e(TAG, "Firebase initialization failed: " + e.getMessage());
        }
    }

    // Add this method to update device token
    public void updateDeviceToken(String deviceCode, String token) {
        Log.d(TAG, "Updating device token for: " + deviceCode);

        if (!isNetworkAvailable()) {
            Log.w(TAG, "No network available for token update");
            return;
        }

        if (db == null) {
            Log.e(TAG, "Firestore not initialized");
            return;
        }

        Map<String, Object> updateData = new HashMap<>();
        updateData.put("fcmToken", token);
        updateData.put("lastOnline", System.currentTimeMillis());
        updateData.put("isOnline", true);

        db.collection("devices").document(deviceCode)
                .update(updateData)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "✅ Device token updated successfully: " + deviceCode);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "❌ Failed to update device token: " + e.getMessage());
                    // If update fails (document might not exist), try set with merge
                    saveDeviceInfo(deviceCode, token);
                });
    }

    // Add this method to listen for connection status
    public void listenForConnectionStatus(String myCode, String partnerCode, MainActivity activity) {
        if (!isNetworkAvailable()) {
            Log.w(TAG, "No network - cannot listen for connection status");
            return;
        }

        if (connectionStatusListener != null) {
            connectionStatusListener.remove();
        }

        String connectionId = myCode.compareTo(partnerCode) < 0 ?
                myCode + "_" + partnerCode : partnerCode + "_" + myCode;

        connectionStatusListener = db.collection("connections").document(connectionId)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        Log.e(TAG, "Connection status listen error: " + error.getMessage());
                        return;
                    }

                    if (snapshot != null && snapshot.exists()) {
                        Boolean isActive = snapshot.getBoolean("isActive");
                        if (isActive != null && isActive) {
                            Log.d(TAG, "Connection is active: " + connectionId);
                            activity.updateConnectionStatus(partnerCode, true);
                        } else {
                            Log.d(TAG, "Connection is inactive: " + connectionId);
                            activity.updateConnectionStatus(partnerCode, false);
                        }
                    } else {
                        Log.d(TAG, "Connection does not exist: " + connectionId);
                        activity.updateConnectionStatus(partnerCode, false);
                    }
                });
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager connectivityManager =
                (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo activeNetworkInfo = connectivityManager.getActiveNetworkInfo();
        return activeNetworkInfo != null && activeNetworkInfo.isConnected();
    }

    public void registerDevice(String deviceCode) {
        Log.d(TAG, "Registering device with code: " + deviceCode);

        FirebaseMessaging.getInstance().getToken()
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful() && task.getResult() != null) {
                        String token = task.getResult();
                        saveDeviceInfo(deviceCode, token);
                    } else {
                        Log.e(TAG, "FCM token failed, saving device without token", task.getException());
                        // Save device even without FCM token for basic functionality
                        saveDeviceInfo(deviceCode, "no_token");
                    }
                });
    }

    private void saveDeviceInfo(String deviceCode, String fcmToken) {
        Map<String, Object> deviceData = new HashMap<>();
        deviceData.put("fcmToken", fcmToken);
        deviceData.put("lastOnline", System.currentTimeMillis());
        deviceData.put("isOnline", true);
        deviceData.put("appVersion", "1.0");
        deviceData.put("registeredAt", System.currentTimeMillis());

        db.collection("devices").document(deviceCode)
                .set(deviceData)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "✅ Device successfully registered in Firebase: " + deviceCode);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "❌ Device registration failed: " + e.getMessage());
                    showToast("Device registration failed: " + e.getMessage());
                });
    }

    public void checkIfUserExists(String targetCode, UserCheckCallback callback) {
        Log.d(TAG, "Checking if user exists: " + targetCode);

        db.collection("devices").document(targetCode)
                .get()
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful()) {
                        if (task.getResult() != null && task.getResult().exists()) {
                            Log.d(TAG, "✅ User found: " + targetCode);
                            callback.onUserExists(targetCode);
                        } else {
                            Log.d(TAG, "❌ User not found: " + targetCode);
                            callback.onUserNotFound(targetCode);
                        }
                    } else {
                        Log.e(TAG, "❌ Error checking user: " + task.getException());
                        callback.onError("Network error: " + task.getException().getMessage());
                    }
                });
    }

    public void sendConnectionRequest(String fromCode, String toCode) {
        Log.d(TAG, "Attempting to send request from " + fromCode + " to " + toCode);

        // First check if the target user exists
        checkIfUserExists(toCode, new UserCheckCallback() {
            @Override
            public void onUserExists(String targetCode) {
                // User exists, send the connection request
                sendConnectionRequestToUser(fromCode, toCode);
            }

            @Override
            public void onUserNotFound(String targetCode) {
                showToast("User with code " + targetCode + " not found.\nMake sure they have the app installed and opened.");
            }

            @Override
            public void onError(String error) {
                showToast("Error: " + error);
            }
        });
    }

    private void sendConnectionRequestToUser(String fromCode, String toCode) {
        Map<String, Object> request = new HashMap<>();
        request.put("fromCode", fromCode);
        request.put("toCode", toCode);
        request.put("timestamp", System.currentTimeMillis());
        request.put("status", "pending");

        String requestId = fromCode + "_" + toCode;

        db.collection("connectionRequests").document(requestId)
                .set(request)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "✅ Connection request sent successfully: " + requestId);
                    showToast("✅ Connection request sent to " + toCode + "!\nThey will receive a notification.");

                    // Also update the device's lastOnline timestamp
                    updateDeviceActivity(fromCode);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "❌ Failed to send connection request: " + e.getMessage());
                    showToast("Failed to send request: " + e.getMessage());
                });
    }

    private void updateDeviceActivity(String deviceCode) {
        Map<String, Object> updateData = new HashMap<>();
        updateData.put("lastOnline", System.currentTimeMillis());
        updateData.put("isOnline", true);

        db.collection("devices").document(deviceCode)
                .update(updateData)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "Device activity updated: " + deviceCode);
                });
    }

    public void listenForConnectionRequests(String myCode, MainActivity activity) {
        if (connectionRequestListener != null) {
            connectionRequestListener.remove();
        }

        connectionRequestListener = db.collection("connectionRequests")
                .whereEqualTo("toCode", myCode)
                .whereEqualTo("status", "pending")
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        Log.e(TAG, "Listen error: " + error.getMessage());
                        return;
                    }

                    if (snapshots != null && !snapshots.isEmpty()) {
                        for (var doc : snapshots.getDocuments()) {
                            String fromCode = doc.getString("fromCode");
                            String requestId = doc.getId();
                            if (fromCode != null) {
                                Log.d(TAG, "📩 Received connection request from: " + fromCode);
                                activity.showConnectionRequestDialog(fromCode, requestId);
                            }
                        }
                    }
                });
    }

    public void respondToConnectionRequest(String requestId, boolean accepted, String myCode, String partnerCode) {
        Map<String, Object> update = new HashMap<>();
        update.put("status", accepted ? "accepted" : "rejected");
        update.put("respondedAt", System.currentTimeMillis());

        db.collection("connectionRequests").document(requestId)
                .update(update)
                .addOnSuccessListener(aVoid -> {
                    if (accepted) {
                        createConnection(myCode, partnerCode);
                        showToast("✅ Connected with " + partnerCode + "!");
                    } else {
                        showToast("Connection rejected");
                    }
                })
                .addOnFailureListener(e -> {
                    showToast("Error: " + e.getMessage());
                });
    }

    private void createConnection(String code1, String code2) {
        String connectionId = code1.compareTo(code2) < 0 ? code1 + "_" + code2 : code2 + "_" + code1;

        Map<String, Object> connection = new HashMap<>();
        connection.put("user1", code1);
        connection.put("user2", code2);
        connection.put("connectedAt", System.currentTimeMillis());
        connection.put("isActive", true);

        db.collection("connections").document(connectionId)
                .set(connection)
                .addOnSuccessListener(aVoid -> {
                    Log.d(TAG, "✅ Connection created: " + connectionId);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "❌ Failed to create connection: " + e.getMessage());
                });
    }

    private void showToast(String message) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show();
    }

    // Callback interface for user existence check
    public interface UserCheckCallback {
        void onUserExists(String targetCode);
        void onUserNotFound(String targetCode);
        void onError(String error);
    }

    public void cleanup() {
        if (connectionRequestListener != null) {
            connectionRequestListener.remove();
        }
        if (connectionStatusListener != null) {
            connectionStatusListener.remove();
        }
    }
}
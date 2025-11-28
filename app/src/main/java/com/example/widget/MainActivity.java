package com.example.widget;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {

    private SharedPreferences prefs;
    private TextView tvConnectionCode, tvConnectionStatus;
    private EditText etPartnerCode;
    private Button btnCopyCode, btnConnect, btnViewPhotos;
    private LinearLayout llPhotosSection;
    private String deviceCode;
    private FirebaseManager firebaseManager;

    private static final String TAG = "MainActivity";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences("PhotoSharePrefs", MODE_PRIVATE);
        tvConnectionCode = findViewById(R.id.tv_connection_code);
        tvConnectionStatus = findViewById(R.id.tv_connection_status);
        etPartnerCode = findViewById(R.id.et_partner_code);
        btnCopyCode = findViewById(R.id.btn_copy_code);
        btnConnect = findViewById(R.id.btn_connect);
        btnViewPhotos = findViewById(R.id.btn_view_photos);
        llPhotosSection = findViewById(R.id.ll_photos_section);

        // Initialize Firebase
        firebaseManager = FirebaseManager.getInstance(this);

        // Generate or load dedicated device code
        deviceCode = generateDeviceCode();
        loadExistingCode();

        // 🔥 IMPORTANT: Register device with Firebase
        registerDeviceWithFirebase();

        btnCopyCode.setOnClickListener(v -> copyCodeToClipboard());
        btnConnect.setOnClickListener(v -> connectToPartner());
        btnViewPhotos.setOnClickListener(v -> viewSharedPhotos());

        Log.d(TAG, "MainActivity created with device code: " + deviceCode);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Update device activity when app comes to foreground
        registerDeviceWithFirebase();

        // Start listening for incoming connection requests
        if (firebaseManager != null) {
            firebaseManager.listenForConnectionRequests(deviceCode, this);
        }

        // Check existing connection status
        checkConnectionStatus();

        Log.d(TAG, "MainActivity resumed - device code: " + deviceCode);
    }

    private String generateDeviceCode() {
        String savedCode = prefs.getString("my_code", "");
        if (savedCode.isEmpty()) {
            // Create a unique code based on device ID + random string
            String deviceId = android.provider.Settings.Secure.getString(
                    getContentResolver(),
                    android.provider.Settings.Secure.ANDROID_ID
            );

            // Generate a consistent 8-character code
            String uniqueCode = generateConsistentCode(deviceId);
            prefs.edit().putString("my_code", uniqueCode).apply();

            Log.d(TAG, "Generated new device code: " + uniqueCode);
            return uniqueCode;
        }

        Log.d(TAG, "Using existing device code: " + savedCode);
        return savedCode;
    }

    private String generateConsistentCode(String deviceId) {
        // Create a consistent 8-character code from device ID
        if (deviceId == null || deviceId.isEmpty()) {
            deviceId = "default_device_id_" + System.currentTimeMillis();
        }

        // Use hash of device ID and add some randomness for uniqueness
        int hash = Math.abs(deviceId.hashCode());
        String baseCode = Integer.toHexString(hash).toUpperCase();

        // Ensure it's exactly 8 characters
        if (baseCode.length() > 8) {
            return baseCode.substring(0, 8);
        } else if (baseCode.length() < 8) {
            // Pad with zeros if needed
            return String.format("%8s", baseCode).replace(' ', '0');
        }

        return baseCode;
    }

    private void registerDeviceWithFirebase() {
        // Register this device with its unique code
        if (firebaseManager != null && deviceCode != null && !deviceCode.isEmpty()) {
            firebaseManager.registerDevice(deviceCode);
            Log.d(TAG, "Device registered with Firebase, code: " + deviceCode);
        } else {
            Log.e(TAG, "Cannot register device - firebaseManager: " + firebaseManager + ", deviceCode: " + deviceCode);
        }
    }

    private void loadExistingCode() {
        String partnerCode = prefs.getString("partner_code", "");

        tvConnectionCode.setText("Your Code: " + deviceCode);

        if (!partnerCode.isEmpty()) {
            tvConnectionStatus.setText("Status: Connected to " + partnerCode);
            // Show the photos section when connected
            llPhotosSection.setVisibility(View.VISIBLE);
            // Listen for connection updates
            if (firebaseManager != null) {
                firebaseManager.listenForConnectionStatus(deviceCode, partnerCode, this);
            }
        } else {
            tvConnectionStatus.setText("Status: Not Connected");
            // Hide the photos section when not connected
            llPhotosSection.setVisibility(View.GONE);
        }
    }

    private void copyCodeToClipboard() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("Connection Code", deviceCode);
        clipboard.setPrimaryClip(clip);

        Toast.makeText(this, "Code copied to clipboard: " + deviceCode, Toast.LENGTH_LONG).show();

        showMessage(
                "Code Copied!\n\n" +
                        "Share this code with your partner:\n" +
                        deviceCode + "\n\n" +
                        "They need to enter this code in their app to connect with you."
        );
    }

    private void connectToPartner() {
        String partnerCode = etPartnerCode.getText().toString().trim().toUpperCase();
        if (partnerCode.length() != 8) {
            etPartnerCode.setError("Enter valid 8-character code");
            return;
        }

        if (partnerCode.equals(deviceCode)) {
            etPartnerCode.setError("Cannot connect to your own code");
            return;
        }

        Log.d(TAG, "Attempting to connect to partner: " + partnerCode);

        // Use Firebase to send the request
        if (firebaseManager != null) {
            firebaseManager.sendConnectionRequest(deviceCode, partnerCode);

            // Listen for connection response
            firebaseManager.listenForConnectionStatus(deviceCode, partnerCode, this);
        } else {
            Toast.makeText(this, "Firebase not initialized", Toast.LENGTH_LONG).show();
        }

        etPartnerCode.setText("");
        tvConnectionStatus.setText("Status: Request sent to " + partnerCode);

        PhotoShareWidget.updateWidget(this);
    }

    // 🔥 THIS IS THE BUTTON THAT OPENS THE ALL_PHOTO ACTIVITY
    private void viewSharedPhotos() {
        Intent intent = new Intent(MainActivity.this, all_photo.class);
        startActivity(intent);
    }

    private void checkConnectionStatus() {
        String partnerCode = prefs.getString("partner_code", "");
        if (!partnerCode.isEmpty()) {
            tvConnectionStatus.setText("Status: Connected to " + partnerCode);
            llPhotosSection.setVisibility(View.VISIBLE);
        }
    }

    // Method to show connection request dialog (called from FirebaseManager)
    public void showConnectionRequestDialog(String fromCode, String requestId) {
        runOnUiThread(() -> {
            androidx.appcompat.app.AlertDialog.Builder builder = new androidx.appcompat.app.AlertDialog.Builder(this);
            builder.setTitle("📩 Connection Request")
                    .setMessage("User with code:\n" +
                            "**" + fromCode + "**\n\n" +
                            "wants to connect with you and share photos!\n\n" +
                            "Do you want to accept this connection?")
                    .setPositiveButton("✅ Accept", (dialog, which) -> {
                        // Accept connection
                        if (firebaseManager != null) {
                            firebaseManager.respondToConnectionRequest(requestId, true, deviceCode, fromCode);
                        }

                        prefs.edit()
                                .putString("partner_code", fromCode)
                                .apply();

                        tvConnectionStatus.setText("Status: Connected to " + fromCode);
                        llPhotosSection.setVisibility(View.VISIBLE); // Show photos section

                        showMessage(
                                "Connection Accepted! ✅\n\n" +
                                        "You are now connected with: " + fromCode + "\n\n" +
                                        "You can now share photos through the home screen widget."
                        );
                        PhotoShareWidget.updateWidget(this);
                    })
                    .setNegativeButton("❌ Reject", (dialog, which) -> {
                        // Reject connection
                        if (firebaseManager != null) {
                            firebaseManager.respondToConnectionRequest(requestId, false, deviceCode, fromCode);
                        }
                        showMessage("Connection rejected ❌");
                        PhotoShareWidget.updateWidget(this);
                    })
                    .setCancelable(false)
                    .show();
        });
    }

    // Method to update connection status (called from FirebaseManager)
    public void updateConnectionStatus(String partnerCode, boolean connected) {
        runOnUiThread(() -> {
            if (connected) {
                prefs.edit().putString("partner_code", partnerCode).apply();
                tvConnectionStatus.setText("Status: Connected to " + partnerCode);
                llPhotosSection.setVisibility(View.VISIBLE); // Show photos section
                showMessage("Connected with " + partnerCode + "! 🎉");
            } else {
                prefs.edit().remove("partner_code").apply();
                tvConnectionStatus.setText("Status: Not Connected");
                llPhotosSection.setVisibility(View.GONE); // Hide photos section
            }
            PhotoShareWidget.updateWidget(this);
        });
    }

    private void showMessage(String message) {
        androidx.appcompat.app.AlertDialog.Builder builder = new androidx.appcompat.app.AlertDialog.Builder(this);
        builder.setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (firebaseManager != null) {
            firebaseManager.cleanup();
        }
    }
}
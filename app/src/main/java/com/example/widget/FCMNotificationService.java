package com.example.widget;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;
import java.util.Random;

public class FCMNotificationService extends FirebaseMessagingService {

    private static final String TAG = "FCMNotificationService";
    private static final String CHANNEL_ID = "photo_share_channel";
    private static final String CHANNEL_NAME = "Photo Share Notifications";

    @Override
    public void onMessageReceived(RemoteMessage remoteMessage) {
        Log.d(TAG, "From: " + remoteMessage.getFrom());

        // Check if message contains a data payload
        if (remoteMessage.getData().size() > 0) {
            Log.d(TAG, "Message data payload: " + remoteMessage.getData());
            handleDataMessage(remoteMessage.getData());
        }

        // Check if message contains a notification payload
        if (remoteMessage.getNotification() != null) {
            Log.d(TAG, "Message Notification Body: " + remoteMessage.getNotification().getBody());
            sendNotification(
                    remoteMessage.getNotification().getTitle(),
                    remoteMessage.getNotification().getBody(),
                    remoteMessage.getData()
            );
        }
    }

    private void handleDataMessage(Map<String, String> data) {
        String type = data.get("type");
        String fromCode = data.get("fromCode");
        String requestId = data.get("requestId");

        Log.d(TAG, "Handling data message - Type: " + type + ", From: " + fromCode);

        SharedPreferences prefs = getSharedPreferences("PhotoSharePrefs", MODE_PRIVATE);

        if ("connection_request".equals(type) && fromCode != null) {
            // Save the incoming request to SharedPreferences
            prefs.edit().putString("incoming_request_from", fromCode).apply();

            // Show notification
            sendNotification(
                    "📩 Connection Request",
                    "User " + fromCode + " wants to connect with you!",
                    data
            );

            // Update widget
            PhotoShareWidget.updateWidget(this);

        } else if ("connection_accepted".equals(type) && fromCode != null) {
            // Connection was accepted by the other user
            prefs.edit().putString("partner_code", fromCode).apply();

            sendNotification(
                    "✅ Connection Accepted",
                    "You are now connected with " + fromCode + "!",
                    data
            );

            PhotoShareWidget.updateWidget(this);

        } else if ("connection_rejected".equals(type)) {
            sendNotification(
                    "❌ Connection Rejected",
                    "Your connection request was rejected",
                    data
            );

        } else if ("new_photo".equals(type)) {
            sendNotification(
                    "📸 New Photo Received",
                    "You received a new photo from your partner!",
                    data
            );

            PhotoShareWidget.updateWidget(this);
        }
    }

    private void sendNotification(String title, String messageBody, Map<String, String> data) {
        Intent intent = new Intent(this, MainActivity.class);

        // Add data to intent for specific actions
        if (data != null && data.containsKey("fromCode")) {
            intent.putExtra("fromCode", data.get("fromCode"));
        }
        if (data != null && data.containsKey("type")) {
            intent.putExtra("notificationType", data.get("type"));
        }

        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

        PendingIntent pendingIntent = PendingIntent.getActivity(
                this,
                generateRequestCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationManager notificationManager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);

        // Create notification channel for Android O and above
        createNotificationChannel(notificationManager);

        NotificationCompat.Builder notificationBuilder =
                new NotificationCompat.Builder(this, CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_photo_placeholder)
                        .setContentTitle(title)
                        .setContentText(messageBody)
                        .setAutoCancel(true)
                        .setContentIntent(pendingIntent)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setDefaults(NotificationCompat.DEFAULT_ALL)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(messageBody));

        // Use different notification IDs for different types to avoid overwriting
        int notificationId = generateNotificationId(data);
        notificationManager.notify(notificationId, notificationBuilder.build());

        Log.d(TAG, "Notification sent - ID: " + notificationId + ", Title: " + title);
    }

    private void createNotificationChannel(NotificationManager notificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Notifications for photo sharing and connection requests");
            channel.enableLights(true);
            channel.enableVibration(true);
            channel.setLockscreenVisibility(NotificationCompat.VISIBILITY_PUBLIC);

            notificationManager.createNotificationChannel(channel);
        }
    }

    private int generateNotificationId(Map<String, String> data) {
        // Generate unique ID based on content to avoid overwriting important notifications
        if (data != null && data.containsKey("fromCode")) {
            return data.get("fromCode").hashCode() & 0x7fffffff; // Ensure positive
        }
        return new Random().nextInt(10000) + 1000; // Random ID between 1000-10999
    }

    private int generateRequestCode() {
        return (int) System.currentTimeMillis() & 0xffff; // Use timestamp for unique request code
    }

    @Override
    public void onNewToken(String token) {
        Log.d(TAG, "Refreshed FCM token: " + token);

        // Send the new token to Firebase
        SharedPreferences prefs = getSharedPreferences("PhotoSharePrefs", MODE_PRIVATE);
        String deviceCode = prefs.getString("my_code", "");

        if (!deviceCode.isEmpty()) {
            // Update device token in Firebase
            FirebaseManager firebaseManager = FirebaseManager.getInstance(this);
            if (firebaseManager != null) {
                firebaseManager.updateDeviceToken(deviceCode, token);
                Log.d(TAG, "Token updated for device: " + deviceCode);
            } else {
                Log.e(TAG, "FirebaseManager is null, cannot update token");
            }
        } else {
            Log.w(TAG, "Device code not found, cannot update token");

            // Save token temporarily to update later when device code is available
            prefs.edit().putString("pending_fcm_token", token).apply();
        }
    }

    // Helper method to handle pending token
    public static void handlePendingToken(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("PhotoSharePrefs", Context.MODE_PRIVATE);
        String pendingToken = prefs.getString("pending_fcm_token", "");
        String deviceCode = prefs.getString("my_code", "");

        if (!pendingToken.isEmpty() && !deviceCode.isEmpty()) {
            FirebaseManager firebaseManager = FirebaseManager.getInstance(context);
            if (firebaseManager != null) {
                firebaseManager.updateDeviceToken(deviceCode, pendingToken);
                prefs.edit().remove("pending_fcm_token").apply();
                Log.d(TAG, "Pending token updated for device: " + deviceCode);
            }
        }
    }
}
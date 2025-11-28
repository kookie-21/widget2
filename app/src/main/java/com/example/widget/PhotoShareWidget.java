package com.example.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QueryDocumentSnapshot;

public class PhotoShareWidget extends AppWidgetProvider {

    private static final String TAG = "PhotoShareWidget";
    private FirebaseFirestore db;

    public PhotoShareWidget() {
        db = FirebaseFirestore.getInstance();
    }

    public static void updateWidget(Context context) {
        AppWidgetManager appWidgetManager = AppWidgetManager.getInstance(context);
        ComponentName thisWidget = new ComponentName(context, PhotoShareWidget.class);
        int[] appWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget);

        Intent updateIntent = new Intent(context, PhotoShareWidget.class);
        updateIntent.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        updateIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds);
        context.sendBroadcast(updateIntent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int appWidgetId : appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId);
        }
    }

    private void updateAppWidget(Context context, AppWidgetManager appWidgetManager, int appWidgetId) {
        SharedPreferences prefs = context.getSharedPreferences("PhotoSharePrefs", Context.MODE_PRIVATE);

        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_photo_share);

        String myCode = prefs.getString("my_code", "");
        String partnerCode = prefs.getString("partner_code", "");

        Log.d(TAG, "Widget Update - My Code: " + myCode + ", Partner Code: " + partnerCode);

        // Load the most recent photo from Firestore
        loadLatestPhotoFromFirestore(context, views, myCode, partnerCode, appWidgetId);

        // Remove all click intents from the widget background
        // No setupButtonIntents() call - no buttons to set up

        appWidgetManager.updateAppWidget(appWidgetId, views);
    }

    private void loadLatestPhotoFromFirestore(Context context, RemoteViews views, String myCode, String partnerCode, int appWidgetId) {
        Log.d(TAG, "Loading photo - MyCode: " + myCode + ", PartnerCode: " + partnerCode);

        if (myCode.isEmpty() || partnerCode.isEmpty()) {
            Log.d(TAG, "No partner connected or setup incomplete");
            views.setImageViewResource(R.id.iv_received_photo, R.drawable.ic_photo_placeholder);
            views.setViewVisibility(R.id.overlay_no_partner, View.VISIBLE);
            setupPhotoClickIntent(context, views, appWidgetId, null, false);
            return;
        }

        String connectionId = myCode.compareTo(partnerCode) < 0 ?
                myCode + "_" + partnerCode : partnerCode + "_" + myCode;

        Log.d(TAG, "Querying Firestore for connection: " + connectionId);

        db.collection("shared_photos")
                .whereEqualTo("connectionId", connectionId)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(1)
                .get()
                .addOnSuccessListener(queryDocumentSnapshots -> {
                    Log.d(TAG, "Firestore query successful, found: " + queryDocumentSnapshots.size() + " photos");

                    if (!queryDocumentSnapshots.isEmpty()) {
                        QueryDocumentSnapshot document = (QueryDocumentSnapshot) queryDocumentSnapshots.getDocuments().get(0);
                        String imageData = document.getString("imageData");

                        if (imageData != null && !imageData.isEmpty()) {
                            Log.d(TAG, "Photo data found, decoding...");
                            byte[] decodedBytes = Base64.decode(imageData, Base64.DEFAULT);
                            Bitmap bitmap = BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.length);

                            if (bitmap != null) {
                                Log.d(TAG, "Bitmap decoded successfully");
                                AppWidgetManager appWidgetManager = AppWidgetManager.getInstance(context);
                                ComponentName thisWidget = new ComponentName(context, PhotoShareWidget.class);
                                int[] appWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget);

                                for (int widgetId : appWidgetIds) {
                                    RemoteViews updatedViews = new RemoteViews(context.getPackageName(), R.layout.widget_photo_share);
                                    updatedViews.setImageViewBitmap(R.id.iv_received_photo, bitmap);
                                    updatedViews.setViewVisibility(R.id.overlay_no_partner, View.GONE);
                                    setupPhotoClickIntent(context, updatedViews, widgetId, imageData, true);
                                    appWidgetManager.updateAppWidget(widgetId, updatedViews);
                                }
                                return;
                            } else {
                                Log.d(TAG, "Bitmap decoding failed");
                            }
                        } else {
                            Log.d(TAG, "No image data in document");
                        }
                    } else {
                        Log.d(TAG, "No photos found in Firestore");
                    }

                    // No photos found or error
                    setPlaceholderImage(context, appWidgetId, true);
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Firestore query failed: " + e.getMessage());
                    setPlaceholderImage(context, appWidgetId, true);
                });
    }

    private void setPlaceholderImage(Context context, int appWidgetId, boolean hasPartner) {
        AppWidgetManager appWidgetManager = AppWidgetManager.getInstance(context);
        ComponentName thisWidget = new ComponentName(context, PhotoShareWidget.class);
        int[] appWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget);

        for (int widgetId : appWidgetIds) {
            RemoteViews updatedViews = new RemoteViews(context.getPackageName(), R.layout.widget_photo_share);
            updatedViews.setImageViewResource(R.id.iv_received_photo, R.drawable.ic_photo_placeholder);

            if (hasPartner) {
                updatedViews.setViewVisibility(R.id.overlay_no_partner, View.GONE);
                setupPhotoClickIntent(context, updatedViews, widgetId, null, true);
            } else {
                updatedViews.setViewVisibility(R.id.overlay_no_partner, View.VISIBLE);
                setupPhotoClickIntent(context, updatedViews, widgetId, null, false);
            }

            appWidgetManager.updateAppWidget(widgetId, updatedViews);
        }
    }

    private void setupPhotoClickIntent(Context context, RemoteViews views, int appWidgetId, String imageData, boolean hasPartner) {
        Intent photoIntent;

        if (hasPartner && imageData != null && !imageData.isEmpty()) {
            // Open FullScreenPhotoActivity with the actual photo data
            photoIntent = new Intent(context, FullScreenPhotoActivity.class);
            photoIntent.putExtra("photo_data", imageData);
            photoIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        } else if (hasPartner) {
            // Has partner but no photo, open photos activity
            photoIntent = new Intent(context, all_photo.class);
            photoIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        } else {
            // No partner connected, open main activity to setup connection
            photoIntent = new Intent(context, MainActivity.class);
            photoIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }

        PendingIntent photoPendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId * 10,
                photoIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        // Only set click intent on the photo, not the widget background
        views.setOnClickPendingIntent(R.id.iv_received_photo, photoPendingIntent);

        // Also set click intent on the overlay if it's visible
        views.setOnClickPendingIntent(R.id.overlay_no_partner, photoPendingIntent);
    }

    @Override
    public void onEnabled(Context context) {
        db = FirebaseFirestore.getInstance();
        Log.d(TAG, "Widget enabled");
    }

    @Override
    public void onDisabled(Context context) {
        Log.d(TAG, "Widget disabled");
    }
}
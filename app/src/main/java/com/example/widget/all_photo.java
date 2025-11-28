package com.example.widget;

import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class all_photo extends AppCompatActivity {

    private static final int PICK_IMAGE_REQUEST = 1001;
    private static final String TAG = "AllPhotosActivity";
    private static final int MAX_IMAGE_SIZE = 500000; // 500KB max to avoid Firestore limits

    private RecyclerView photosRecyclerView;
    private ProgressBar progressBar, pbUpload;
    private TextView tvEmptyState, tvUploadStatus, tvUploadPercent;
    private LinearLayout llUploadProgress;
    private Button btnBack, btnRefresh, btnSharePhoto;
    private PhotoAdapter photoAdapter;
    private List<PhotoItem> photoList;
    private FirebaseFirestore db;
    private String deviceCode, partnerCode;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_all_photo);

        // Initialize views
        photosRecyclerView = findViewById(R.id.photos_recycler_view);
        progressBar = findViewById(R.id.progress_bar);
        pbUpload = findViewById(R.id.pb_upload);
        tvEmptyState = findViewById(R.id.tv_empty_state);
        tvUploadStatus = findViewById(R.id.tv_upload_status);
        tvUploadPercent = findViewById(R.id.tv_upload_percent);
        llUploadProgress = findViewById(R.id.ll_upload_progress);
        btnBack = findViewById(R.id.btn_back);
        btnRefresh = findViewById(R.id.btn_refresh);
        btnSharePhoto = findViewById(R.id.btn_share_photo);

        // Initialize Firestore
        db = FirebaseFirestore.getInstance();
        prefs = getSharedPreferences("PhotoSharePrefs", MODE_PRIVATE);

        deviceCode = prefs.getString("my_code", "");
        partnerCode = prefs.getString("partner_code", "");

        // Setup RecyclerView
        setupRecyclerView();

        // Set up click listeners
        btnBack.setOnClickListener(v -> finish());
        btnRefresh.setOnClickListener(v -> loadSharedPhotos());
        btnSharePhoto.setOnClickListener(v -> selectPhotoFromGallery());

        // Load photos
        loadSharedPhotos();
    }

    private void setupRecyclerView() {
        photoList = new ArrayList<>();
        photoAdapter = new PhotoAdapter(this, photoList);

        GridLayoutManager layoutManager = new GridLayoutManager(this, 3);
        photosRecyclerView.setLayoutManager(layoutManager);
        photosRecyclerView.setAdapter(photoAdapter);

        // Set item click listener
        photoAdapter.setOnItemClickListener((position, photoItem) -> {
            // Open full screen photo view
            Intent intent = new Intent(all_photo.this, FullScreenPhotoActivity.class);
            intent.putExtra("photo_data", photoItem.getImageData());
            startActivity(intent);
        });
    }

    private void selectPhotoFromGallery() {
        if (partnerCode.isEmpty()) {
            Toast.makeText(this, "You need to be connected to a partner to share photos", Toast.LENGTH_LONG).show();
            return;
        }

        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);

        try {
            startActivityForResult(Intent.createChooser(intent, "Select Photo"), PICK_IMAGE_REQUEST);
        } catch (Exception e) {
            Toast.makeText(this, "No gallery app found", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == PICK_IMAGE_REQUEST && resultCode == RESULT_OK) {
            if (data != null && data.getData() != null) {
                Uri imageUri = data.getData();
                uploadPhotoToFirestore(imageUri);
            }
        }
    }

    private void uploadPhotoToFirestore(Uri imageUri) {
        if (partnerCode.isEmpty()) {
            Toast.makeText(this, "Not connected to any partner", Toast.LENGTH_SHORT).show();
            return;
        }

        showUploadProgress(true, "Preparing photo...");

        try {
            InputStream inputStream = getContentResolver().openInputStream(imageUri);
            if (inputStream != null) {
                // Decode and compress the image
                Bitmap originalBitmap = BitmapFactory.decodeStream(inputStream);
                inputStream.close();

                if (originalBitmap != null) {
                    // Compress image to reduce size
                    Bitmap compressedBitmap = compressBitmap(originalBitmap);
                    String base64Image = bitmapToBase64(compressedBitmap);

                    if (base64Image.length() > MAX_IMAGE_SIZE) {
                        showUploadProgress(false, "");
                        Toast.makeText(this, "Image too large. Please choose a smaller photo.", Toast.LENGTH_LONG).show();
                        return;
                    }

                    // Save to Firestore
                    savePhotoToFirestore(base64Image);
                } else {
                    showUploadProgress(false, "");
                    Toast.makeText(this, "Could not read the image", Toast.LENGTH_SHORT).show();
                }
            }
        } catch (Exception e) {
            showUploadProgress(false, "");
            Log.e(TAG, "Error processing image: " + e.getMessage());
            Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private Bitmap compressBitmap(Bitmap bitmap) {
        // Calculate aspect ratio
        int originalWidth = bitmap.getWidth();
        int originalHeight = bitmap.getHeight();
        float aspectRatio = (float) originalWidth / originalHeight;

        // Target dimensions for thumbnail
        int targetWidth = 800;
        int targetHeight = (int) (targetWidth / aspectRatio);

        // Scale down the image
        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true);
    }

    private String bitmapToBase64(Bitmap bitmap) {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        // Compress to JPEG with 70% quality
        bitmap.compress(Bitmap.CompressFormat.JPEG, 70, byteArrayOutputStream);
        byte[] byteArray = byteArrayOutputStream.toByteArray();
        return Base64.encodeToString(byteArray, Base64.DEFAULT);
    }

    private void savePhotoToFirestore(String base64Image) {
        updateUploadProgress(25, "Uploading...");

        String connectionId = deviceCode.compareTo(partnerCode) < 0 ?
                deviceCode + "_" + partnerCode : partnerCode + "_" + deviceCode;

        String photoId = "photo_" + System.currentTimeMillis();

        Map<String, Object> photoData = new HashMap<>();
        photoData.put("imageData", base64Image);
        photoData.put("senderCode", deviceCode);
        photoData.put("receiverCode", partnerCode);
        photoData.put("timestamp", System.currentTimeMillis());
        photoData.put("connectionId", connectionId);

        updateUploadProgress(50, "Saving...");

        db.collection("shared_photos")
                .document(photoId)
                .set(photoData)
                .addOnSuccessListener(aVoid -> {
                    showUploadProgress(false, "");
                    Toast.makeText(this, "Photo shared successfully!", Toast.LENGTH_SHORT).show();
                    Log.d(TAG, "Photo saved to Firestore: " + photoId);

                    // Refresh the photo list
                    loadSharedPhotos();
                })
                .addOnFailureListener(e -> {
                    showUploadProgress(false, "");
                    Log.e(TAG, "Failed to save photo: " + e.getMessage());
                    Toast.makeText(this, "Upload failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
    }

    private void showUploadProgress(boolean show, String status) {
        runOnUiThread(() -> {
            if (show) {
                llUploadProgress.setVisibility(View.VISIBLE);
                tvUploadStatus.setText(status);
                pbUpload.setProgress(0);
                tvUploadPercent.setText("0%");
            } else {
                llUploadProgress.setVisibility(View.GONE);
            }
        });
    }

    private void updateUploadProgress(int percent, String status) {
        runOnUiThread(() -> {
            tvUploadPercent.setText(percent + "%");
            tvUploadStatus.setText(status);
            pbUpload.setProgress(percent);
        });
    }

    private void loadSharedPhotos() {
        if (partnerCode.isEmpty()) {
            showEmptyState("Not connected to any partner");
            return;
        }

        showLoading(true);

        String connectionId = deviceCode.compareTo(partnerCode) < 0 ?
                deviceCode + "_" + partnerCode : partnerCode + "_" + deviceCode;

        db.collection("shared_photos")
                .whereEqualTo("connectionId", connectionId)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .get()
                .addOnSuccessListener(queryDocumentSnapshots -> {
                    List<PhotoItem> loadedPhotos = new ArrayList<>();

                    for (QueryDocumentSnapshot document : queryDocumentSnapshots) {
                        String imageData = document.getString("imageData");
                        String senderCode = document.getString("senderCode");
                        long timestamp = document.getLong("timestamp");

                        if (imageData != null && !imageData.isEmpty()) {
                            PhotoItem photo = new PhotoItem();
                            photo.setImageData(imageData);
                            photo.setSenderCode(senderCode);
                            photo.setTimestamp(timestamp);
                            photo.setDocumentId(document.getId());
                            loadedPhotos.add(photo);
                        }
                    }

                    runOnUiThread(() -> {
                        photoList.clear();
                        photoList.addAll(loadedPhotos);
                        photoAdapter.notifyDataSetChanged();

                        if (loadedPhotos.isEmpty()) {
                            showEmptyState("No photos shared yet\nTap the Share button to add photos!");
                        } else {
                            showContent();
                        }
                        showLoading(false);
                    });

                    Log.d(TAG, "Loaded " + loadedPhotos.size() + " photos from Firestore");
                })
                .addOnFailureListener(e -> {
                    Log.e(TAG, "Error loading photos: " + e.getMessage());
                    runOnUiThread(() -> {
                        showLoading(false);
                        showEmptyState("Failed to load photos: " + e.getMessage());
                        Toast.makeText(this, "Error loading photos", Toast.LENGTH_SHORT).show();
                    });
                });
    }

    private void showLoading(boolean loading) {
        runOnUiThread(() -> {
            progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
            photosRecyclerView.setVisibility(loading ? View.GONE : View.VISIBLE);
            tvEmptyState.setVisibility(View.GONE);
        });
    }

    private void showEmptyState(String message) {
        runOnUiThread(() -> {
            progressBar.setVisibility(View.GONE);
            photosRecyclerView.setVisibility(View.GONE);
            tvEmptyState.setVisibility(View.VISIBLE);
            tvEmptyState.setText(message);
        });
    }

    private void showContent() {
        runOnUiThread(() -> {
            progressBar.setVisibility(View.GONE);
            photosRecyclerView.setVisibility(View.VISIBLE);
            tvEmptyState.setVisibility(View.GONE);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadSharedPhotos();
    }
}
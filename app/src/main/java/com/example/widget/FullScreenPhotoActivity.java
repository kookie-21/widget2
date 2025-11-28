package com.example.widget;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import androidx.appcompat.app.AppCompatActivity;

public class FullScreenPhotoActivity extends AppCompatActivity {

    private ProgressBar progressBar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_full_screen_photo);

        ImageView fullScreenImage = findViewById(R.id.iv_full_screen);
        progressBar = findViewById(R.id.progress_bar);
        String photoData = getIntent().getStringExtra("photo_data");

        if (photoData != null && !photoData.isEmpty()) {
            progressBar.setVisibility(View.VISIBLE);

            // Decode Base64 to Bitmap
            byte[] decodedBytes = Base64.decode(photoData, Base64.DEFAULT);
            Bitmap bitmap = BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.length);

            if (bitmap != null) {
                fullScreenImage.setImageBitmap(bitmap);
            } else {
                fullScreenImage.setImageResource(R.drawable.ic_photo_placeholder);
            }

            progressBar.setVisibility(View.GONE);
        } else {
            fullScreenImage.setImageResource(R.drawable.ic_photo_placeholder);
        }

        // Close on click
        fullScreenImage.setOnClickListener(v -> finish());
    }
}
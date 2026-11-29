package com.petcare.app.util;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Firebase Storage now requires a paid Blaze plan even for free-tier usage
 * (a Google policy change), so instead of uploading photos to Storage, this
 * app stores them as compressed, Base64-encoded strings directly inside the
 * Firestore document. Firestore documents cap out at 1MB, so photos are
 * resized down before encoding.
 */
public class ImageUtils {

    private static final int DEFAULT_MAX_DIMENSION = 400; // px - pet / task photos
    private static final int DEFAULT_JPEG_QUALITY = 70;

    private ImageUtils() {
        // static helpers only
    }

    /** Reads the image at uri, downsizes it, and returns it as a Base64 JPEG string
     *  (small size - used for pet and task photos). */
    public static String uriToCompressedBase64(ContentResolver resolver, Uri uri) throws IOException {
        return uriToCompressedBase64(resolver, uri, DEFAULT_MAX_DIMENSION, DEFAULT_JPEG_QUALITY);
    }

    /** Same, with a custom size/quality - the profile picture uses a larger size
     *  so it still looks sharp when opened full-screen. Safe to call off the main thread. */
    public static String uriToCompressedBase64(ContentResolver resolver, Uri uri,
                                               int maxDimension, int quality) throws IOException {
        Bitmap bitmap = decodeScaled(resolver, uri, maxDimension);
        if (bitmap == null) {
            throw new IOException("This image format isn't supported");
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output);
        String base64 = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);

        // Already decoded - put it straight in the cache so showing it is instant.
        bitmapCache.put(base64, bitmap);
        return base64;
    }

    /** Small in-memory cache of already-decoded bitmaps, keyed by the raw
     *  Base64 string, so a photo is only decoded once however many times a
     *  list row or screen shows it. */
    private static final int MAX_CACHE_ENTRIES = 40;
    private static final java.util.Map<String, Bitmap> bitmapCache =
            java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, Bitmap> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            });

    /** Decodes a Base64 string (as produced above) back into a Bitmap. Cached,
     *  but a cache miss decodes on the calling thread - for list rows and other
     *  UI code prefer {@link #loadInto}, which never blocks the main thread. */
    public static Bitmap base64ToBitmap(String base64) {
        Bitmap cached = bitmapCache.get(base64);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        byte[] bytes = Base64.decode(base64, Base64.NO_WRAP);
        Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (decoded != null) {
            bitmapCache.put(base64, decoded);
        }
        return decoded;
    }

    private static final ExecutorService decodeExecutor = Executors.newFixedThreadPool(2);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    /** Shows a Base64 photo in an ImageView without blocking the UI thread:
     *  a cached photo appears immediately, otherwise the placeholder is shown
     *  while the photo decodes in the background. Safe to call from
     *  onBindViewHolder - a recycled row never receives another row's photo. */
    public static void loadInto(ImageView view, String base64, int placeholderRes) {
        if (base64 == null || base64.isEmpty()) {
            view.setTag(null);
            view.setImageResource(placeholderRes);
            return;
        }

        Bitmap cached = bitmapCache.get(base64);
        if (cached != null && !cached.isRecycled()) {
            view.setTag(base64);
            view.setImageBitmap(cached);
            return;
        }

        view.setTag(base64);
        view.setImageResource(placeholderRes);
        decodeExecutor.execute(() -> {
            Bitmap decoded;
            try {
                decoded = base64ToBitmap(base64);
            } catch (Exception e) {
                return;
            }
            if (decoded == null) return;
            mainHandler.post(() -> {
                if (view.getTag() == base64) { // still the photo this view is meant to show
                    view.setImageBitmap(decoded);
                }
            });
        });
    }

    // ---------- Decoding ----------

    private static Bitmap decodeScaled(ContentResolver resolver, Uri uri, int maxDimension) throws IOException {
        // API 28+: ImageDecoder handles HEIC/WebP, EXIF rotation and
        // downscaling in one go. Software allocator so the result can be compressed.
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                ImageDecoder.Source source = ImageDecoder.createSource(resolver, uri);
                return ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int width = info.getSize().getWidth();
                    int height = info.getSize().getHeight();
                    int largest = Math.max(width, height);
                    if (largest > maxDimension) {
                        float scale = (float) maxDimension / largest;
                        decoder.setTargetSize(Math.max(1, Math.round(width * scale)),
                                Math.max(1, Math.round(height * scale)));
                    }
                });
            } catch (Exception ignored) {
                // fall through to the BitmapFactory path below
            }
        }
        return legacyDecode(resolver, uri, maxDimension);
    }

    private static Bitmap legacyDecode(ContentResolver resolver, Uri uri, int maxDimension) throws IOException {
        // First pass: just read the dimensions, without loading the full image into memory
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream stream = resolver.openInputStream(uri)) {
            if (stream == null) throw new IOException("Couldn't open that photo");
            BitmapFactory.decodeStream(stream, null, bounds);
        }

        int sampleSize = 1;
        int largestSide = Math.max(bounds.outWidth, bounds.outHeight);
        while (largestSide / sampleSize > maxDimension * 2) {
            sampleSize *= 2;
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        Bitmap decoded;
        try (InputStream stream = resolver.openInputStream(uri)) {
            if (stream == null) throw new IOException("Couldn't open that photo");
            decoded = BitmapFactory.decodeStream(stream, null, options);
        }
        if (decoded == null) {
            throw new IOException("This image format isn't supported");
        }

        decoded = applyExifRotation(resolver, uri, decoded);
        return resizeToMax(decoded, maxDimension);
    }

    private static Bitmap applyExifRotation(ContentResolver resolver, Uri uri, Bitmap bitmap) {
        try (InputStream stream = resolver.openInputStream(uri)) {
            if (stream == null) return bitmap;
            android.media.ExifInterface exif = new android.media.ExifInterface(stream);
            int orientation = exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
            int degrees;
            switch (orientation) {
                case android.media.ExifInterface.ORIENTATION_ROTATE_90: degrees = 90; break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_180: degrees = 180; break;
                case android.media.ExifInterface.ORIENTATION_ROTATE_270: degrees = 270; break;
                default: return bitmap;
            }
            Matrix matrix = new Matrix();
            matrix.postRotate(degrees);
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        } catch (Exception e) {
            return bitmap; // orientation is a nicety - never fail the upload over it
        }
    }

    private static Bitmap resizeToMax(Bitmap bitmap, int maxDimension) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width <= maxDimension && height <= maxDimension) {
            return bitmap;
        }

        float scale = width >= height
                ? (float) maxDimension / width
                : (float) maxDimension / height;
        int newWidth = Math.round(width * scale);
        int newHeight = Math.round(height * scale);
        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true);
    }
}

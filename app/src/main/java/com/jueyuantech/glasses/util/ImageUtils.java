package com.jueyuantech.glasses.util;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public final class ImageUtils {

    private ImageUtils() {
    }

    public static File compressImage(File file, int maxWidth, int maxHeight, long maxFileSize) {
        if (file == null || !file.exists()) {
            return null;
        }

        Bitmap bitmap = null;
        ByteArrayOutputStream stream = null;
        FileOutputStream fos = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), options);

            int srcWidth = options.outWidth;
            int srcHeight = options.outHeight;

            int degree = getRotateDegree(file.getAbsolutePath());
            if (degree == 90 || degree == 270) {
                srcWidth = options.outHeight;
                srcHeight = options.outWidth;
            }

            if (srcWidth > 0
                    && srcHeight > 0
                    && file.length() <= maxFileSize
                    && srcWidth <= maxWidth
                    && srcHeight <= maxHeight
                    && degree == 0) {
                return file;
            }

            int inSampleSize = 1;
            if (srcWidth > maxWidth || srcHeight > maxHeight) {
                int widthRatio = Math.round((float) srcWidth / (float) maxWidth);
                int heightRatio = Math.round((float) srcHeight / (float) maxHeight);
                inSampleSize = Math.min(widthRatio, heightRatio);
                if (inSampleSize < 1) {
                    inSampleSize = 1;
                }
            }

            options.inJustDecodeBounds = false;
            options.inSampleSize = inSampleSize;

            bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (bitmap == null) {
                return null;
            }

            if (degree != 0) {
                Matrix matrix = new Matrix();
                matrix.postRotate((float) degree);
                Bitmap rotatedBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
                if (rotatedBitmap != bitmap) {
                    bitmap.recycle();
                    bitmap = rotatedBitmap;
                }
            }

            if (bitmap.getWidth() > maxWidth || bitmap.getHeight() > maxHeight) {
                float scaleWidth = (float) maxWidth / (float) bitmap.getWidth();
                float scaleHeight = (float) maxHeight / (float) bitmap.getHeight();
                float scale = Math.min(scaleWidth, scaleHeight);
                Matrix matrix = new Matrix();
                matrix.postScale(scale, scale);
                Bitmap newBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
                if (newBitmap != bitmap) {
                    bitmap.recycle();
                    bitmap = newBitmap;
                }
            }

            int quality = 100;
            stream = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream);
            while (stream.size() > maxFileSize && quality > 5) {
                stream.reset();
                quality -= 5;
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream);
            }

            if (stream.size() > maxFileSize) {
                return null;
            }

            fos = new FileOutputStream(file);
            fos.write(stream.toByteArray());
            fos.flush();
            return file;
        } catch (Throwable t) {
            t.printStackTrace();
            return null;
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException ignored) {
                }
            }
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                }
            }
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }

    private static int getRotateDegree(String path) {
        int degree = 0;
        try {
            ExifInterface exifInterface = new ExifInterface(path);
            int orientation = exifInterface.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) {
                degree = 90;
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) {
                degree = 180;
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) {
                degree = 270;
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
        return degree;
    }
}


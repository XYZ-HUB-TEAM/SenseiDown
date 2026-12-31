package com.videofetch.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Frame-by-frame lossless PNG extractor modal for Video Studio.
 * Steps exactly by 1 frame (1000 / fps ms) and can send captured frames straight to Image Studio.
 */
public class FrameExtractorDialog {
    public interface OnFrameSavedListener {
        void onSaved(DownloadItem item, boolean openedInEditor);
    }

    public static void show(Activity activity, VideoStudioEngine.VideoSpecs specs, long initialPosMs, OnFrameSavedListener listener) {
        if (activity == null || activity.isFinishing() || specs == null) return;

        final Context appCtx = activity.getApplicationContext();
        final double fps = (specs.fps > 1.0 && specs.fps <= 240.0) ? specs.fps : 30.0;
        final double frameMs = 1000.0 / fps;
        final long durationMs = Math.max(1000L, Math.round(specs.durationSec > 0 ? specs.durationSec * 1000.0 : 10000.0));
        final long[] curMs = new long[]{Math.max(0L, Math.min(durationMs - 1L, initialPosMs))};
        final boolean[] saving = new boolean[]{false};

        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final AtomicInteger decodeSeq = new AtomicInteger(0);
        final MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        final boolean[] mmrReady = new boolean[]{false};
        final Bitmap[] currentBmp = new Bitmap[]{null};

        View root = LayoutInflater.from(activity).inflate(R.layout.dialog_frame_extractor, null);
        View previewBox = root.findViewById(R.id.framePreviewBox);
        final float rPx = 12f * activity.getResources().getDisplayMetrics().density;
        previewBox.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rPx);
            }
        });
        previewBox.setClipToOutline(true);

        TextView tvSub = root.findViewById(R.id.tvFrameSub);
        ImageView ivPreview = root.findViewById(R.id.ivFramePreview);
        ProgressBar loading = root.findViewById(R.id.frameLoading);
        TextView tvReadout = root.findViewById(R.id.tvFrameReadout);
        TextView tvDims = root.findViewById(R.id.tvFrameDims);
        SeekBar seek = root.findViewById(R.id.seekFrameTime);
        TextView btnSave = root.findViewById(R.id.btnSaveFramePng);
        TextView btnEdit = root.findViewById(R.id.btnEditFrameStudio);

        tvSub.setText((specs.displayName != null ? specs.displayName : "Video")
                + " · " + String.format(Locale.US, "%.2f fps", fps));
        if (specs.width > 0 && specs.height > 0) {
            tvDims.setText(specs.width + "×" + specs.height + " PNG");
        }
        seek.setMax((int) Math.min(Integer.MAX_VALUE, durationMs));
        seek.setProgress((int) Math.min(seek.getMax(), curMs[0]));

        AlertDialog dialog = new AlertDialog.Builder(activity, R.style.ObsidianDialog)
                .setView(root)
                .setCancelable(true)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        final Runnable updateReadout = () -> {
            long ms = curMs[0];
            long frameIdx = Math.max(0L, Math.round(ms / frameMs));
            tvReadout.setText(formatTimestampMs(ms) + " · Frame #" + frameIdx);
        };
        updateReadout.run();

        final Runnable requestDecode = () -> {
            final int mySeq = decodeSeq.incrementAndGet();
            final long targetMs = curMs[0];
            updateReadout.run();
            loading.setVisibility(View.VISIBLE);
            worker.execute(() -> {
                if (mySeq != decodeSeq.get()) return;
                if (!mmrReady[0]) {
                    try {
                        if (specs.localPath != null && new File(specs.localPath).canRead()) {
                            mmr.setDataSource(specs.localPath);
                        } else if (specs.contentUri != null) {
                            mmr.setDataSource(appCtx, Uri.parse(specs.contentUri));
                        }
                        mmrReady[0] = true;
                    } catch (Throwable t) {
                        mainHandler.post(() -> {
                            if (!dialog.isShowing()) return;
                            loading.setVisibility(View.GONE);
                            Toast.makeText(activity, "Could not open video for frames", Toast.LENGTH_SHORT).show();
                        });
                        return;
                    }
                }
                if (mySeq != decodeSeq.get()) return;
                Bitmap bmp = null;
                try {
                    long us = targetMs * 1000L;
                    if (Build.VERSION.SDK_INT >= 27) {
                        int dstW = specs.width > 0 ? Math.min(960, specs.width) : 960;
                        int dstH = specs.height > 0 ? Math.min(960, specs.height) : 960;
                        if (specs.width > 0 && specs.height > 0) {
                            float ratio = Math.min(1f, 960f / Math.max(specs.width, specs.height));
                            dstW = Math.max(64, Math.round(specs.width * ratio));
                            dstH = Math.max(64, Math.round(specs.height * ratio));
                        }
                        bmp = mmr.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, dstW, dstH);
                    } else {
                        bmp = mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST);
                    }
                } catch (Throwable ignored) {
                }
                final Bitmap outBmp = bmp;
                mainHandler.post(() -> {
                    if (mySeq != decodeSeq.get() || !dialog.isShowing()) {
                        if (outBmp != null && !outBmp.isRecycled()) outBmp.recycle();
                        return;
                    }
                    loading.setVisibility(View.GONE);
                    if (outBmp != null) {
                        Bitmap old = currentBmp[0];
                        currentBmp[0] = outBmp;
                        ivPreview.setImageBitmap(outBmp);
                        if (old != null && old != outBmp && !old.isRecycled()) old.recycle();
                    }
                });
            });
        };

        final android.view.View.OnClickListener stepListener = v -> {
            if (saving[0]) return;
            UiFeedback.tap(v);
            int id = v.getId();
            double deltaFrames = id == R.id.btnStepBack10 ? -10.0
                    : id == R.id.btnStepBack1 ? -1.0
                    : id == R.id.btnStepFwd1 ? 1.0 : 10.0;
            long next = Math.max(0L, Math.min(durationMs - 1L, Math.round(curMs[0] + deltaFrames * frameMs)));
            curMs[0] = next;
            seek.setProgress((int) Math.min(seek.getMax(), next));
            requestDecode.run();
        };
        root.findViewById(R.id.btnStepBack10).setOnClickListener(stepListener);
        root.findViewById(R.id.btnStepBack1).setOnClickListener(stepListener);
        root.findViewById(R.id.btnStepFwd1).setOnClickListener(stepListener);
        root.findViewById(R.id.btnStepFwd10).setOnClickListener(stepListener);

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || saving[0]) return;
                curMs[0] = progress;
                updateReadout.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (saving[0]) return;
                curMs[0] = seekBar.getProgress();
                requestDecode.run();
            }
        });

        final Runnable closeClean = () -> {
            try {
                dialog.dismiss();
            } catch (Throwable ignored) {
            }
        };
        root.findViewById(R.id.btnFrameClose).setOnClickListener(v -> closeClean.run());

        final java.util.function.Consumer<Boolean> doCapture = openInStudio -> {
            if (saving[0]) return;
            saving[0] = true;
            btnSave.setEnabled(false);
            btnEdit.setEnabled(false);
            btnSave.setAlpha(0.5f);
            btnEdit.setAlpha(0.5f);
            loading.setVisibility(View.VISIBLE);
            final long targetMs = curMs[0];
            final long frameIdx = Math.max(0L, Math.round(targetMs / frameMs));
            worker.execute(() -> {
                File tmpPng = null;
                Bitmap full = null;
                try {
                    if (!mmrReady[0]) {
                        if (specs.localPath != null && new File(specs.localPath).canRead()) {
                            mmr.setDataSource(specs.localPath);
                        } else if (specs.contentUri != null) {
                            mmr.setDataSource(appCtx, Uri.parse(specs.contentUri));
                        }
                        mmrReady[0] = true;
                    }
                    full = mmr.getFrameAtTime(targetMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST);
                    if (full == null) throw new IllegalStateException("Frame decode failed");
                    tmpPng = new File(appCtx.getCacheDir(), "frame_" + UUID.randomUUID().toString().substring(0, 8) + ".png");
                    try (FileOutputStream fos = new FileOutputStream(tmpPng)) {
                        full.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    }
                    String baseName = stripExt(specs.displayName != null ? specs.displayName : "Video");
                    String desired = baseName + " (Frame " + frameIdx + ").png";
                    MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(appCtx, tmpPng, desired, "image/png");

                    DownloadItem item = new DownloadItem();
                    item.id = "frm_" + UUID.randomUUID().toString().substring(0, 8);
                    item.title = stripExt(saved.displayName);
                    item.fileName = saved.displayName;
                    item.sourceUrl = specs.contentUri;
                    item.contentUri = saved.contentUri;
                    item.localPath = saved.localPath;
                    item.mimeType = "image/png";
                    item.formatLabel = "PNG · " + full.getWidth() + "×" + full.getHeight();
                    item.platform = "Video Studio";
                    item.sizeBytes = saved.sizeBytes;
                    item.timestamp = System.currentTimeMillis();
                    item.isAudio = false;
                    item.isImage = true;
                    item.thumbPath = ThumbCache.saveThumbnail(appCtx, item.id, full);
                    HistoryStore.addTop(appCtx, item);

                    final Bitmap fullRef = full;
                    mainHandler.post(() -> {
                        if (!fullRef.isRecycled()) fullRef.recycle();
                        saving[0] = false;
                        UiFeedback.success(activity);
                        if (listener != null) listener.onSaved(item, openInStudio);
                        Toast.makeText(activity,
                                openInStudio ? "Saved frame — opening Image Studio" : "Saved PNG to Library",
                                Toast.LENGTH_SHORT).show();
                        if (openInStudio) {
                            try {
                                dialog.dismiss();
                            } catch (Throwable ignored) {
                            }
                            Intent ed = new Intent(activity, ImageEditorActivity.class);
                            ed.putExtra(ImageEditorActivity.EXTRA_URI, item.contentUri);
                            if (item.localPath != null) ed.putExtra(ImageEditorActivity.EXTRA_LOCAL_PATH, item.localPath);
                            ed.putExtra(ImageEditorActivity.EXTRA_TITLE, item.title);
                            activity.startActivity(ed);
                        } else {
                            loading.setVisibility(View.GONE);
                            btnSave.setEnabled(true);
                            btnEdit.setEnabled(true);
                            btnSave.setAlpha(1f);
                            btnEdit.setAlpha(1f);
                        }
                    });
                } catch (Throwable t) {
                    if (full != null && !full.isRecycled()) full.recycle();
                    mainHandler.post(() -> {
                        saving[0] = false;
                        loading.setVisibility(View.GONE);
                        btnSave.setEnabled(true);
                        btnEdit.setEnabled(true);
                        btnSave.setAlpha(1f);
                        btnEdit.setAlpha(1f);
                        Toast.makeText(activity, "Frame save failed: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                    });
                } finally {
                    if (tmpPng != null) tmpPng.delete();
                }
            });
        };

        btnSave.setOnClickListener(v -> doCapture.accept(false));
        btnEdit.setOnClickListener(v -> doCapture.accept(true));

        dialog.setOnDismissListener(d -> {
            decodeSeq.incrementAndGet();
            worker.execute(() -> {
                try {
                    mmr.release();
                } catch (Throwable ignored) {
                }
            });
            worker.shutdown();
            Bitmap old = currentBmp[0];
            currentBmp[0] = null;
            if (old != null && !old.isRecycled()) old.recycle();
        });

        dialog.show();
        requestDecode.run();
    }

    private static String formatTimestampMs(long totalMs) {
        long ms = totalMs % 1000L;
        long totalSec = totalMs / 1000L;
        long sec = totalSec % 60L;
        long min = (totalSec / 60L) % 60L;
        long hrs = totalSec / 3600L;
        if (hrs > 0) {
            return String.format(Locale.US, "%d:%02d:%02d.%03d", hrs, min, sec, ms);
        }
        return String.format(Locale.US, "%02d:%02d.%03d", min, sec, ms);
    }

    private static String stripExt(String n) {
        int d = n.lastIndexOf('.');
        return d > 0 ? n.substring(0, d) : n;
    }
}

package com.stego.threads;

import com.stego.exceptions.CorruptStegoDataException;
import com.stego.exceptions.InsufficientPixelCapacityException;
import com.stego.exceptions.InvalidCarrierImageException;
import com.stego.io.StegoEngine;
import com.stego.models.SecretNotePayload;

import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * MULTITHREADING: implements Runnable so the heavy pixel work runs on a background thread,
 * NOT on the Swing Event Dispatch Thread (EDT). Swing is not thread-safe, so every UI update
 * made from here is wrapped in SwingUtilities.invokeLater(), which queues it onto the EDT.
 */
public class StegoWorkerThread implements Runnable {

    public enum Mode { ENCODE, DECODE }

    /** Callbacks are always delivered on the EDT. */
    public interface Callback {
        void onSuccess(String statusMessage, SecretNotePayload decodedPayload);
        void onFailure(Exception error);
        void onFinished();
    }

    private final Mode mode;
    private final BufferedImage image;
    private final SecretNotePayload payload;   // used for ENCODE only
    private final String key;
    private final File outputFile;             // used for ENCODE only
    private final JProgressBar progressBar;
    private final Callback callback;

    public StegoWorkerThread(Mode mode, BufferedImage image, SecretNotePayload payload, String key,
                             File outputFile, JProgressBar progressBar, Callback callback) {
        this.mode = mode;
        this.image = image;
        this.payload = payload;
        this.key = key;
        this.outputFile = outputFile;
        this.progressBar = progressBar;
        this.callback = callback;
    }

    @Override
    public void run() {                         // runs on the worker thread
        try {
            updateProgress(0, "Starting...");
            if (mode == Mode.ENCODE) {
                runEncode();
            } else {
                runDecode();
            }
        } catch (InsufficientPixelCapacityException | InvalidCarrierImageException
                 | CorruptStegoDataException | IOException ex) {
            fail(ex);                           // all checked exceptions end up here
        } catch (RuntimeException ex) {
            fail(ex);                           // unexpected bugs: still report, don't die silently
        } finally {
            SwingUtilities.invokeLater(() -> callback.onFinished());   // always re-enable the UI
        }
    }

    private void runEncode() throws InsufficientPixelCapacityException,
            InvalidCarrierImageException, IOException {

        updateProgress(5, "Serializing + XOR scrambling...");
        byte[] packet = StegoEngine.buildPacket(payload, key);

        updateProgress(10, "Copying carrier image...");
        BufferedImage target;
        synchronized (image) {                  // lock the source image while we read all its pixels
            target = StegoEngine.createTarget(image);
        }

        // *** THREAD SYNCHRONIZATION ***
        // synchronized(target) takes the object's intrinsic lock (monitor). While we modify
        // the pixels, no other thread that synchronizes on the same image can read or write it,
        // so the image is never seen half-written. The lock is released automatically when the
        // block ends, even if an exception is thrown.
        synchronized (target) {
            StegoEngine.embedPacket(target, packet,
                    percent -> updateProgress(10 + percent * 80 / 100, "Hiding bits in pixel LSBs..."));
        }

        updateProgress(92, "Saving lossless PNG...");
        StegoEngine.savePng(target, outputFile);
        updateProgress(100, "Done");

        final String msg = "Encoded " + packet.length + " bytes into " + outputFile.getName();
        SwingUtilities.invokeLater(() -> callback.onSuccess(msg, null));
    }

    private void runDecode() throws InvalidCarrierImageException, CorruptStegoDataException {
        updateProgress(5, "Reading pixel LSBs...");
        byte[] body;
        synchronized (image) {                  // same lock discipline while reading pixels
            body = StegoEngine.extractPacketBody(image,
                    percent -> updateProgress(5 + percent * 80 / 100, "Extracting LSB bits..."));
        }

        updateProgress(90, "XOR un-scrambling + deserializing...");
        final SecretNotePayload result = StegoEngine.reconstruct(body, key);
        updateProgress(100, "Done");

        final String msg = "Decoded: " + result.getSummary();
        SwingUtilities.invokeLater(() -> callback.onSuccess(msg, result));
    }

    /** Thread-safe progress update: the actual Swing calls happen on the EDT. */
    private void updateProgress(final int value, final String text) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                progressBar.setValue(value);
                progressBar.setString(text);
            }
        });
    }

    private void fail(final Exception ex) {
        SwingUtilities.invokeLater(() -> callback.onFailure(ex));
    }
}
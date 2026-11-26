package com.stego.ui;

import com.stego.exceptions.CorruptStegoDataException;
import com.stego.exceptions.InsufficientPixelCapacityException;
import com.stego.exceptions.InvalidCarrierImageException;
import com.stego.io.StegoEngine;
import com.stego.models.SecretNotePayload;
import com.stego.models.StegoPayload;
import com.stego.threads.StegoWorkerThread;

import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Date;

/** Main window: BorderLayout with toolbar (NORTH), JSplitPane (CENTER), status bar (SOUTH). */
public class StegoVaultFrame extends JFrame {

    // --- Toolbar widgets
    private final JButton loadButton   = new JButton("Load PNG Image");
    private final JButton encodeButton = new JButton("Encode & Save PNG");
    private final JButton decodeButton = new JButton("Decode from PNG");
    private final JTextField titleField = new JTextField("My Secret", 14);
    private final JTextField keyField   = new JTextField("key123", 10);

    // --- Centre widgets
    private final JLabel imageLabel = new JLabel("Load a PNG image to begin", SwingConstants.CENTER);
    private final JTextArea messageArea = new JTextArea();

    // --- Status bar widgets
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final JLabel statusLabel = new JLabel("No image loaded");

    // --- State
    private BufferedImage carrierImage;
    private File carrierFile;
    private String imageInfo = "No image loaded";

    public StegoVaultFrame() {
        super("Steganography Vault - PNG Secret Data Hider");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(5, 5));

        add(buildToolbar(), BorderLayout.NORTH);
        add(buildCenter(),  BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);

        // EVENT HANDLING: one ActionListener (inner class) registered on all three buttons
        ButtonHandler handler = new ButtonHandler();
        loadButton.addActionListener(handler);
        encodeButton.addActionListener(handler);
        decodeButton.addActionListener(handler);

        setSize(1150, 700);
        setLocationRelativeTo(null);
    }

    private JPanel buildToolbar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        bar.add(loadButton);
        bar.add(new JLabel("Secret Title:"));
        bar.add(titleField);
        bar.add(new JLabel("XOR Key:"));
        bar.add(keyField);
        bar.add(encodeButton);
        bar.add(decodeButton);
        return bar;
    }

    private JSplitPane buildCenter() {
        JScrollPane left = new JScrollPane(imageLabel);          // image preview, scrolls if large
        left.setBorder(BorderFactory.createTitledBorder("Carrier Image Preview"));

        messageArea.setLineWrap(true);
        messageArea.setWrapStyleWord(true);
        JScrollPane right = new JScrollPane(messageArea);        // type secret / view decoded text
        right.setBorder(BorderFactory.createTitledBorder("Secret Message / Decoded Output"));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        split.setResizeWeight(0.55);
        split.setDividerLocation(620);
        return split;
    }

    private JPanel buildStatusBar() {
        progressBar.setStringPainted(true);
        progressBar.setString("Idle");
        progressBar.setPreferredSize(new Dimension(280, 22));

        JPanel bar = new JPanel(new BorderLayout(10, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        bar.add(statusLabel, BorderLayout.CENTER);
        bar.add(progressBar, BorderLayout.EAST);
        return bar;
    }

    // =====================================================================
    // INNER CLASS: non-static, so it can use the frame's fields and methods directly
    // =====================================================================
    private class ButtonHandler implements ActionListener {
        @Override
        public void actionPerformed(ActionEvent e) {
            Object source = e.getSource();
            if (source == loadButton)        onLoad();
            else if (source == encodeButton) onEncode();
            else if (source == decodeButton) onDecode();
        }
    }

    // ---------------------------------------------------------------------
    private void onLoad() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("PNG images (*.png)", "png"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;

        File file = chooser.getSelectedFile();
        try {
            BufferedImage img = StegoEngine.loadPng(file);       // may throw InvalidCarrierImageException
            carrierImage = img;
            carrierFile = file;
            imageLabel.setText(null);
            imageLabel.setIcon(new ImageIcon(img));

            long capacity = StegoPayload.CapacityCalculator.maxCapacityBytes(img).longValue();
            imageInfo = String.format("%s | %d x %d px | Max capacity: %d bytes (%d after header)",
                    file.getName(), img.getWidth(), img.getHeight(), capacity,
                    Math.max(0, capacity - StegoEngine.HEADER_BYTES));
            statusLabel.setText(imageInfo + " | Ready");
        } catch (InvalidCarrierImageException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(),
                    "Invalid Carrier Image", JOptionPane.ERROR_MESSAGE);
        } finally {
            progressBar.setValue(0);
            progressBar.setString("Idle");
        }
    }

    private void onEncode() {
        if (!inputsOk(true)) return;

        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("PNG images (*.png)", "png"));
        chooser.setSelectedFile(new File("stego_output.png"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

        File out = chooser.getSelectedFile();
        if (!out.getName().toLowerCase().endsWith(".png")) {
            out = new File(out.getParentFile(), out.getName() + ".png");   // always lossless PNG
        }
        if (out.exists() && JOptionPane.showConfirmDialog(this, "Overwrite " + out.getName() + "?",
                "Confirm", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }

        SecretNotePayload payload = new SecretNotePayload(
                titleField.getText(), messageArea.getText(), System.getProperty("user.name"));

        startWorker(new StegoWorkerThread(StegoWorkerThread.Mode.ENCODE, carrierImage, payload,
                keyField.getText(), out, progressBar, newCallback()));
    }

    private void onDecode() {
        if (!inputsOk(false)) return;
        startWorker(new StegoWorkerThread(StegoWorkerThread.Mode.DECODE, carrierImage, null,
                keyField.getText(), null, progressBar, newCallback()));
    }

    /** Basic validation before starting a background job. */
    private boolean inputsOk(boolean needMessage) {
        if (carrierImage == null) {
            JOptionPane.showMessageDialog(this, "Please load a PNG image first.",
                    "No Image", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (keyField.getText().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please enter an XOR key.",
                    "Missing Key", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (needMessage && messageArea.getText().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please type a secret message to hide.",
                    "Empty Message", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        return true;
    }

    private void startWorker(StegoWorkerThread worker) {
        setBusy(true);
        new Thread(worker, "StegoWorker").start();     // heavy work leaves the EDT here
    }

    private void setBusy(boolean busy) {
        loadButton.setEnabled(!busy);
        encodeButton.setEnabled(!busy);
        decodeButton.setEnabled(!busy);
    }

    /** ANONYMOUS INNER CLASS: results arrive back on the EDT, so touching Swing here is safe. */
    private StegoWorkerThread.Callback newCallback() {
        return new StegoWorkerThread.Callback() {
            @Override
            public void onSuccess(String statusMessage, SecretNotePayload decoded) {
                statusLabel.setText(imageInfo + " | " + statusMessage);
                if (decoded != null) {
                    messageArea.setText(formatDecoded(decoded));
                    messageArea.setCaretPosition(0);
                } else {
                    JOptionPane.showMessageDialog(StegoVaultFrame.this, statusMessage,
                            "Encoding Complete", JOptionPane.INFORMATION_MESSAGE);
                }
            }

            @Override
            public void onFailure(Exception error) {
                statusLabel.setText(imageInfo + " | Failed");
                showError(error);
            }

            @Override
            public void onFinished() {
                setBusy(false);
            }
        };
    }

    /** Maps each custom exception type to its own JOptionPane dialog. */
    private void showError(Exception e) {
        String title;
        if (e instanceof InsufficientPixelCapacityException)  title = "Insufficient Pixel Capacity";
        else if (e instanceof InvalidCarrierImageException)   title = "Invalid Carrier Image";
        else if (e instanceof CorruptStegoDataException)      title = "Corrupt Stego Data";
        else                                                  title = "Unexpected Error";
        String text = (e.getMessage() != null) ? e.getMessage() : e.toString();
        JOptionPane.showMessageDialog(this, text, title, JOptionPane.ERROR_MESSAGE);
    }

    private String formatDecoded(SecretNotePayload p) {
        return "=== Decoded Stego Payload ===\n"
             + "Title  : " + p.getTitle() + "\n"
             + "Sender : " + p.getSenderTag() + "\n"
             + "Hidden : " + new Date(p.getTimestamp()) + "\n"
             + "Summary: " + p.getSummary() + "\n"
             + "------------------------------\n"
             + p.getMessage();
    }
}
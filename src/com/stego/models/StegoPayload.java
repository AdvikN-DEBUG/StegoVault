package com.stego.models;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.Serializable;

/**
 * ABSTRACT CLASS implementing two interfaces (Serializable + EncryptablePayload).
 * Shows: protected fields, constructor chaining with this(...), static nested class, wrappers.
 */
public abstract class StegoPayload implements Serializable, EncryptablePayload {
    private static final long serialVersionUID = 1L;

    protected String title;       // protected: visible to subclasses + same package
    protected long timestamp;

    // Constructor chaining with this(...)
    protected StegoPayload() {
        this("Untitled");
    }

    protected StegoPayload(String title) {
        this.title = (title == null || title.trim().isEmpty()) ? "Untitled" : title.trim();
        this.timestamp = System.currentTimeMillis();
    }

    public String getTitle()     { return title; }
    public long getTimestamp()   { return timestamp; }

    /** Plain Java serialization of this object (no XOR; the XOR chain lives in StegoEngine). */
    @Override
    public byte[] toByteArray() {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ObjectOutputStream oos = null;
        try {
            oos = new ObjectOutputStream(bos);
            oos.writeObject(this);
            oos.flush();
        } catch (IOException e) {
            throw new IllegalStateException("Serialization failed", e);
        } finally {
            if (oos != null) {
                try { oos.close(); } catch (IOException ignored) { }
            }
        }
        return bos.toByteArray();
    }

    // getSummary() is left abstract: each subclass must define it.

    /**
     * STATIC NESTED CLASS: belongs to StegoPayload but needs no StegoPayload object.
     * Use as StegoPayload.CapacityCalculator.maxCapacityBytes(image).
     */
    public static class CapacityCalculator {
        private CapacityCalculator() { }

        /**
         * Capacity formula: (width * height * 3) / 8.
         * Each pixel has 3 usable channels (R,G,B) and each channel hides 1 bit,
         * so bits = w*h*3 and bytes = bits / 8.
         * Uses WRAPPER classes Integer and Long (boxing + unboxing).
         */
        public static Long maxCapacityBytes(BufferedImage image) {
            Integer width  = Integer.valueOf(image.getWidth());    // boxing
            Integer height = Integer.valueOf(image.getHeight());
            Long totalBits = Long.valueOf((long) width.intValue() * height.intValue() * 3L);
            return Long.valueOf(totalBits.longValue() / 8L);
        }

        public static boolean fits(BufferedImage image, int payloadBytes) {
            Long capacity = maxCapacityBytes(image);
            return Long.compare(payloadBytes, capacity.longValue()) <= 0;
        }
    }
}
package com.stego.io;

import com.stego.exceptions.CorruptStegoDataException;
import com.stego.exceptions.InsufficientPixelCapacityException;
import com.stego.exceptions.InvalidCarrierImageException;
import com.stego.models.SecretNotePayload;
import com.stego.models.StegoPayload;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * LSB steganography engine.
 *
 * ENCODE = buildPacket -> createTarget -> embedPacket -> savePng
 * DECODE = loadPng -> extractPacketBody -> reconstruct
 * (StegoWorkerThread calls these steps one by one so it can report progress and hold a lock.)
 *
 * Packet layout hidden in the pixels:
 *   [ 'S''T''E''G' ][ 4-byte payload length, big-endian ][ XOR-scrambled serialized payload ]
 */
public final class StegoEngine {

    public static final byte[] MAGIC = { 'S', 'T', 'E', 'G' };   // 4-byte magic header
    public static final int HEADER_BYTES = 8;                    // 4 magic + 4 length

    /** Functional interface so the engine can report progress without knowing about Swing. */
    public interface ProgressListener {
        void onProgress(int percent);
    }

    private StegoEngine() { }

    // =====================================================================
    // ENCODE STEP 1: Serialize -> XOR scramble -> prepend header
    // =====================================================================
    public static byte[] buildPacket(SecretNotePayload payload, String key) throws IOException {
        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ObjectOutputStream oos = null;
        try {
            // STREAM CHAIN (write side):
            //   ObjectOutputStream -> XorCipherOutputStream -> ByteArrayOutputStream
            // writeObject() produces serialized bytes, the XOR layer scrambles each byte,
            // and the ByteArrayOutputStream collects the scrambled bytes in memory.
            oos = new ObjectOutputStream(new XorCipherOutputStream(bos, keyBytes));
            oos.writeObject(payload);
            oos.flush();
        } finally {
            closeQuietly(oos);          // finally: always release the stream
        }
        byte[] body = bos.toByteArray();
        int len = body.length;

        byte[] packet = new byte[HEADER_BYTES + len];
        System.arraycopy(MAGIC, 0, packet, 0, 4);        // bytes 0-3: "STEG"
        // bytes 4-7: length as 4 bytes, using >> to move each byte to the bottom, then cast to byte
        packet[4] = (byte) (len >> 24);
        packet[5] = (byte) (len >> 16);
        packet[6] = (byte) (len >> 8);
        packet[7] = (byte) len;
        System.arraycopy(body, 0, packet, HEADER_BYTES, len);
        return packet;
    }

    // =====================================================================
    // ENCODE STEP 2: copy carrier into a fresh RGB image (our "target")
    // =====================================================================
    public static BufferedImage createTarget(BufferedImage carrier) throws InvalidCarrierImageException {
        validateCarrier(carrier);
        int w = carrier.getWidth(), h = carrier.getHeight();
        BufferedImage target = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] pixels = carrier.getRGB(0, 0, w, h, null, 0, w);   // ARRAY of packed 0xAARRGGBB ints
        target.setRGB(0, 0, w, h, pixels, 0, w);
        return target;
    }

    // =====================================================================
    // ENCODE STEP 3: hide bits in the LSBs.
    // CALLER MUST HOLD synchronized(target): see StegoWorkerThread.
    // =====================================================================
    public static void embedPacket(BufferedImage target, byte[] packet, ProgressListener listener)
            throws InsufficientPixelCapacityException, InvalidCarrierImageException {

        validateCarrier(target);
        long capacity = StegoPayload.CapacityCalculator.maxCapacityBytes(target).longValue();
        if (packet.length > capacity) {
            throw new InsufficientPixelCapacityException(packet.length, capacity);   // 'throw'
        }

        int width = target.getWidth();
        int totalBits = packet.length << 3;            // bytes * 8  (<< 3 is multiply by 8)
        int pixelsNeeded = (totalBits + 2) / 3;        // 3 bits per pixel, rounded up
        int bitIndex = 0;
        int lastPercent = -1;

        for (int px = 0; px < pixelsNeeded; px++) {
            int x = px % width;
            int y = px / width;
            int rgb = target.getRGB(x, y);             // packed int: 0xAARRGGBB

            // up to 3 channels per pixel: ch 0 = Red, 1 = Green, 2 = Blue
            for (int ch = 0; ch < 3 && bitIndex < totalBits; ch++) {

                // Pick the next message bit, MSB first.
                //   packet[bitIndex >> 3]   -> which byte   (>> 3 is divide by 8)
                //   7 - (bitIndex & 7)      -> which bit inside that byte (& 7 is modulo 8)
                //   (... >> n) & 1          -> shift it down and mask off everything else
                int bit = (packet[bitIndex >> 3] >> (7 - (bitIndex & 7))) & 1;

                // Where does this channel's lowest bit live inside the packed pixel?
                //   Red   -> bit 16,  Green -> bit 8,  Blue -> bit 0
                int shift = 16 - (ch << 3);

                // *** LSB REPLACEMENT ***
                //  (1 << shift)     : mask with a single 1 at the channel's LSB position
                //  rgb & ~mask      : CLEAR that LSB (AND with inverted mask)
                //  | (bit << shift) : SET it to our message bit (OR)
                // Example: Red = 1011 0111, bit = 0  ->  1011 0110
                rgb = (rgb & ~(1 << shift)) | (bit << shift);
                bitIndex++;
            }
            target.setRGB(x, y, rgb);

            if (listener != null) {
                int percent = (int) ((long) bitIndex * 100 / totalBits);
                if (percent != lastPercent) { listener.onProgress(percent); lastPercent = percent; }
            }
        }
    }

    // ENCODE STEP 4: lossless PNG output (JPEG would destroy the LSBs)
    public static void savePng(BufferedImage image, File file) throws IOException {
        if (!ImageIO.write(image, "png", file)) {
            throw new IOException("No PNG writer available on this JVM");
        }
    }

    // =====================================================================
    // DECODE STEP 1: load PNG
    // =====================================================================
    public static BufferedImage loadPng(File file) throws InvalidCarrierImageException {
        if (file == null || !file.isFile()) {
            throw new InvalidCarrierImageException("File does not exist: " + file);
        }
        if (!file.getName().toLowerCase().endsWith(".png")) {
            throw new InvalidCarrierImageException("Only lossless PNG files are supported as carriers.");
        }
        try {
            BufferedImage img = ImageIO.read(file);
            if (img == null) {
                throw new InvalidCarrierImageException("File is not a readable PNG image.");
            }
            return img;
        } catch (IOException e) {
            // Convert a low-level IOException into our own checked exception (exception chaining)
            throw new InvalidCarrierImageException("Could not read image: " + e.getMessage(), e);
        }
    }

    // =====================================================================
    // DECODE STEP 2: read LSBs, validate "STEG", return the scrambled payload bytes.
    // CALLER MUST HOLD synchronized(image).
    // =====================================================================
    public static byte[] extractPacketBody(BufferedImage image, ProgressListener listener)
            throws InvalidCarrierImageException, CorruptStegoDataException {

        validateCarrier(image);
        long capacity = StegoPayload.CapacityCalculator.maxCapacityBytes(image).longValue();
        if (capacity < HEADER_BYTES) {
            throw new CorruptStegoDataException("Image is too small to contain a STEG header.");
        }

        byte[] header = readBytes(image, 0, HEADER_BYTES, null);

        for (int i = 0; i < 4; i++) {
            if (header[i] != MAGIC[i]) {
                throw new CorruptStegoDataException("No STEG header found: this PNG has no hidden data.");
            }
        }

        // Rebuild the 4-byte length: & 0xFF removes sign extension, << puts each byte back in place
        int length = ((header[4] & 0xFF) << 24) | ((header[5] & 0xFF) << 16)
                   | ((header[6] & 0xFF) << 8)  |  (header[7] & 0xFF);

        if (length <= 0 || length > capacity - HEADER_BYTES) {
            throw new CorruptStegoDataException("Invalid payload length in header: " + length);
        }
        return readBytes(image, HEADER_BYTES, length, listener);
    }

    /** Reads 'count' bytes starting at 'byteOffset' by collecting one LSB per colour channel. */
    private static byte[] readBytes(BufferedImage image, int byteOffset, int count, ProgressListener listener) {
        int width = image.getWidth();
        byte[] out = new byte[count];
        long startBit = (long) byteOffset << 3;
        int totalBits = count << 3;
        int cachedPixel = -1, cachedRgb = 0, lastPercent = -1;

        for (int i = 0; i < totalBits; i++) {
            long bitPos = startBit + i;
            int pixel   = (int) (bitPos / 3);      // which pixel holds this bit
            int channel = (int) (bitPos % 3);      // 0=R, 1=G, 2=B inside that pixel

            if (pixel != cachedPixel) {            // fetch each pixel only once
                cachedRgb = image.getRGB(pixel % width, pixel / width);
                cachedPixel = pixel;
            }
            int shift = 16 - (channel << 3);
            int bit = (cachedRgb >> shift) & 1;    // *** LSB EXTRACTION: shift down, mask with 1

            // Rebuild the byte MSB-first: shift what we have left by one, then OR in the new bit
            out[i >> 3] = (byte) ((out[i >> 3] << 1) | bit);

            if (listener != null) {
                int percent = (int) ((long) (i + 1) * 100 / totalBits);
                if (percent != lastPercent) { listener.onProgress(percent); lastPercent = percent; }
            }
        }
        return out;
    }

    // =====================================================================
    // DECODE STEP 3: un-scramble + deserialize back into an object
    // =====================================================================
    public static SecretNotePayload reconstruct(byte[] body, String key) throws CorruptStegoDataException {
        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        ObjectInputStream ois = null;
        try {
            // STREAM CHAIN (read side, the exact reverse of encode):
            //   ByteArrayInputStream -> XorCipherInputStream -> ObjectInputStream
            // bytes come out of memory, get XOR-unscrambled, then rebuilt into an object.
            ois = new ObjectInputStream(new XorCipherInputStream(new ByteArrayInputStream(body), keyBytes));
            Object obj = ois.readObject();
            if (!(obj instanceof SecretNotePayload)) {
                throw new CorruptStegoDataException("Hidden data is not a SecretNotePayload.");
            }
            return (SecretNotePayload) obj;
        } catch (IOException e) {
            // A wrong key produces garbage, so ObjectInputStream rejects the stream header
            throw new CorruptStegoDataException("Could not read hidden data: wrong XOR key or damaged PNG.", e);
        } catch (ClassNotFoundException e) {
            throw new CorruptStegoDataException("Hidden data refers to an unknown class.", e);
        } finally {
            closeQuietly(ois);
        }
    }

    // ---------------------------------------------------------------------
    private static void validateCarrier(BufferedImage img) throws InvalidCarrierImageException {
        if (img == null) {
            throw new InvalidCarrierImageException("No carrier image loaded.");
        }
        if (img.getWidth() < 8 || img.getHeight() < 8) {
            throw new InvalidCarrierImageException("Carrier image is too small (minimum 8 x 8 pixels).");
        }
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try { c.close(); } catch (IOException ignored) { }
        }
    }
}
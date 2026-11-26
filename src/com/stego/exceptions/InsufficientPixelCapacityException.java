package com.stego.exceptions;

/** CUSTOM CHECKED EXCEPTION (extends Exception): the payload is too big for the image. */
public class InsufficientPixelCapacityException extends Exception {
    private static final long serialVersionUID = 1L;
    private final long requiredBytes;
    private final long availableBytes;

    public InsufficientPixelCapacityException(long requiredBytes, long availableBytes) {
        super("Payload needs " + requiredBytes + " bytes (including the 8-byte header) but this image "
                + "can only hide " + availableBytes + " bytes. Use a larger image or a shorter message.");
        this.requiredBytes = requiredBytes;
        this.availableBytes = availableBytes;
    }

    public long getRequiredBytes()  { return requiredBytes; }
    public long getAvailableBytes() { return availableBytes; }
}
package com.stego.exceptions;

/** CUSTOM CHECKED EXCEPTION: no "STEG" header, bad length, wrong XOR key or damaged data. */
public class CorruptStegoDataException extends Exception {
    private static final long serialVersionUID = 1L;

    public CorruptStegoDataException(String message) {
        super(message);
    }

    public CorruptStegoDataException(String message, Throwable cause) {
        super(message, cause);
    }
}
package com.stego.exceptions;

/** CUSTOM CHECKED EXCEPTION: the carrier file is missing, not a PNG, unreadable or too small. */
public class InvalidCarrierImageException extends Exception {
    private static final long serialVersionUID = 1L;

    public InvalidCarrierImageException(String message) {
        super(message);
    }

    public InvalidCarrierImageException(String message, Throwable cause) {
        super(message, cause);
    }
}
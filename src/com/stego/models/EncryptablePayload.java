package com.stego.models;

/** INTERFACE: a contract every hideable payload must follow. */
public interface EncryptablePayload {
    byte[] toByteArray();   // raw serialized bytes of the payload
    String getSummary();    // short human-readable description
}
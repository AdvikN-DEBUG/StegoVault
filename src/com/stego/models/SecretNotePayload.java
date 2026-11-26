package com.stego.models;

/** CONCRETE SUBCLASS: a secret text note plus a sender tag. */
public class SecretNotePayload extends StegoPayload {
    private static final long serialVersionUID = 1L;

    private final String message;
    private final String senderTag;

    public SecretNotePayload(String title, String message, String senderTag) {
        super(title);                                   // super(...) constructor call
        this.message = (message == null) ? "" : message;
        this.senderTag = (senderTag == null || senderTag.isEmpty()) ? "anonymous" : senderTag;
    }

    public String getMessage()   { return message; }
    public String getSenderTag() { return senderTag; }

    @Override
    public String getSummary() {
        return "\"" + title + "\" from " + senderTag + " (" + message.length() + " characters)";
    }
}
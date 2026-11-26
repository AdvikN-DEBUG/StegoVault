package com.stego.io;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * CUSTOM FILTER STREAM (decorator pattern): wraps another OutputStream and XORs every
 * byte with a repeating key before passing it on.
 *   scrambled = plain ^ key[position % key.length]
 */
public class XorCipherOutputStream extends FilterOutputStream {
    private final byte[] key;
    private int position = 0;       // index into the repeating key stream

    public XorCipherOutputStream(OutputStream out, byte[] key) {
        super(out);                 // 'out' (protected field of FilterOutputStream) = wrapped stream
        if (key == null || key.length == 0) {
            throw new IllegalArgumentException("XOR key must not be empty");
        }
        this.key = key.clone();
    }

    @Override
    public void write(int b) throws IOException {
        int scrambled = (b ^ key[position % key.length]) & 0xFF;   // XOR, keep low 8 bits
        position++;
        out.write(scrambled);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        for (int i = 0; i < len; i++) {
            write(b[off + i]);      // route every byte through the XOR above
        }
    }
}
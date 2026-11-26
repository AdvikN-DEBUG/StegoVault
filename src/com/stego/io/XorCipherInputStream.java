package com.stego.io;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * CUSTOM FILTER STREAM: the mirror of XorCipherOutputStream.
 * XOR is its own inverse: (p ^ k) ^ k == p, so the same operation un-scrambles.
 */
public class XorCipherInputStream extends FilterInputStream {
    private final byte[] key;
    private int position = 0;

    public XorCipherInputStream(InputStream in, byte[] key) {
        super(in);
        if (key == null || key.length == 0) {
            throw new IllegalArgumentException("XOR key must not be empty");
        }
        this.key = key.clone();
    }

    @Override
    public int read() throws IOException {
        int b = in.read();
        if (b == -1) return -1;                                  // end of stream
        int plain = (b ^ key[position % key.length]) & 0xFF;
        position++;
        return plain;
    }

    // Must override: FilterInputStream would pass bulk reads straight through un-decrypted.
    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        int n = in.read(b, off, len);
        for (int i = 0; i < n; i++) {
            b[off + i] = (byte) (b[off + i] ^ key[position % key.length]);
            position++;
        }
        return n;
    }

    @Override
    public long skip(long n) throws IOException {       // skipping must keep the key position in sync
        long skipped = 0;
        while (skipped < n && read() != -1) skipped++;
        return skipped;
    }

    @Override
    public boolean markSupported() { return false; }
}
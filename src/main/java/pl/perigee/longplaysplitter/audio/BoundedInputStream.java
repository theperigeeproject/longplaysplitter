package pl.perigee.longplaysplitter.audio;

import java.io.IOException;
import java.io.InputStream;

/**
 * A stream that reads at most {@code limit} bytes from its source — used to serve a
 * single HTTP Range of the audio without reading the rest of the file.
 */
public class BoundedInputStream extends InputStream {

    private final InputStream in;
    private long remaining;

    public BoundedInputStream(InputStream in, long limit) {
        this.in = in;
        this.remaining = limit;
    }

    @Override
    public int read() throws IOException {
        if (remaining <= 0) return -1;
        int b = in.read();
        if (b >= 0) remaining--;
        return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (remaining <= 0) return -1;
        int want = (int) Math.min(len, remaining);
        int r = in.read(b, off, want);
        if (r > 0) remaining -= r;
        return r;
    }

    @Override
    public int available() throws IOException {
        return (int) Math.min(in.available(), remaining);
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}

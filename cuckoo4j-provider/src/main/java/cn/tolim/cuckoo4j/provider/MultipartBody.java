package cn.tolim.cuckoo4j.provider;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Minimal {@code multipart/form-data} encoder used for image edit requests.
 *
 * <p>The body is assembled in memory because reference images and generated payloads are bounded
 * by the caller's {@link DownloadPolicy} and the request size. Field names, file names and MIME
 * types are sanitized before they enter a part header.</p>
 */
final class MultipartBody {

    private static final byte[] CRLF = {'\r', '\n'};

    private final String boundary = "cuckoo4j-" + UUID.randomUUID();
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private boolean finished;

    /**
     * @return the value for the {@code Content-Type} request header, including the boundary
     */
    String contentType() {
        return "multipart/form-data; boundary=" + boundary;
    }

    /**
     * Appends a plain text form field.
     *
     * @param name  field name
     * @param value field value, may be empty
     */
    void text(String name, String value) {
        ensureOpen();
        write("--" + boundary);
        write("Content-Disposition: form-data; name=\"" + quote(name) + "\"");
        write("");
        write(value == null ? "" : value);
    }

    /**
     * Appends a binary file part.
     *
     * @param name        field name
     * @param filename    client-side file name
     * @param contentType MIME type of the file
     * @param data        file bytes
     */
    void file(String name, String filename, String contentType, byte[] data) {
        ensureOpen();
        write("--" + boundary);
        write("Content-Disposition: form-data; name=\"" + quote(name) + "\"; filename=\""
                + quote(filename) + "\"");
        write("Content-Type: " + headerValue(contentType));
        write("");
        buffer.writeBytes(data);
        writeBytes(CRLF);
    }

    /**
     * @return the complete multipart request body
     * @throws IllegalStateException if the body was already requested
     */
    byte[] bytes() {
        ensureOpen();
        finished = true;
        write("--" + boundary + "--");
        write("");
        return buffer.toByteArray();
    }

    private void ensureOpen() {
        if (finished) {
            throw new IllegalStateException("Multipart body has already been completed");
        }
    }

    private void write(String line) {
        buffer.writeBytes((line + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(byte[] bytes) {
        buffer.writeBytes(bytes);
    }

    private static String quote(String value) {
        String safe = value == null || value.isBlank() ? "value" : value;
        return safe.replace("\r", " ").replace("\n", " ").replace("\"", "'");
    }

    private static String headerValue(String value) {
        String safe = value == null || value.isBlank() ? "application/octet-stream" : value;
        return safe.replace("\r", "").replace("\n", "");
    }
}
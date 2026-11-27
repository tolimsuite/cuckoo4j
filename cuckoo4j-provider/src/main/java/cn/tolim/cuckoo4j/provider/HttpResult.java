package cn.tolim.cuckoo4j.provider;

import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Raw HTTP response returned by {@link JsonHttpClient}.
 */
public record HttpResult(int statusCode, HttpHeaders headers, byte[] body) {

    public HttpResult {
        Objects.requireNonNull(headers, "headers");
        body = body == null ? new byte[0] : body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    public String bodyAsString() {
        return new String(body, StandardCharsets.UTF_8);
    }

    public String header(String name) {
        return headers.firstValue(name).orElse("");
    }

    public boolean successful() {
        return statusCode >= 200 && statusCode < 300;
    }
}
package com.videogameplatform.api.delivery;

import com.videogameplatform.api.generated.model.ProblemCode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;

/** Reads a small command body within a fixed budget, also when its length is not declared. */
public final class BoundedBody implements HttpInputMessage {
    public static final int MAX_BYTES = 32 * 1024;

    private final HttpHeaders headers;
    private final byte[] bytes;

    private BoundedBody(HttpHeaders headers, byte[] bytes) {
        this.headers = headers;
        this.bytes = bytes;
    }

    public static BoundedBody read(HttpInputMessage input) throws IOException {
        if (input.getHeaders().getContentLength() > MAX_BYTES) {
            throw tooLarge();
        }
        byte[] bytes = input.getBody().readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw tooLarge();
        }
        return new BoundedBody(input.getHeaders(), bytes);
    }

    @Override
    public HttpHeaders getHeaders() {
        return headers;
    }

    @Override
    public InputStream getBody() {
        return new ByteArrayInputStream(bytes);
    }

    private static ApiRequestException tooLarge() {
        return new ApiRequestException(ProblemCode.REQUEST_TOO_LARGE, "/body");
    }
}

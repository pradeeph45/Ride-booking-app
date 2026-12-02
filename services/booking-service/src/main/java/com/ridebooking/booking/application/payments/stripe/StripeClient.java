package com.ridebooking.booking.application.payments.stripe;

import java.io.InputStream;
import java.net.http.HttpClient;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * The thin HTTP layer for Stripe's form-encoded API. 4xx answers are returned (not thrown) so callers can tell a card
 * problem from a configuration problem; network failures and timeouts DO throw, which callers treat as "outcome
 * unknown". The secret key is only ever placed in the Authorization header, never in a URL, a log or an exception.
 */
public class StripeClient {

    /** HTTP status and the parsed JSON body (an empty object when the body was empty or not JSON). */
    public record Response(int status, JsonNode body) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }

        public String errorType() {
            return body.path("error").path("type").asText("");
        }

        public String errorCode() {
            return body.path("error").path("code").asText("");
        }

        public String errorMessage() {
            return body.path("error").path("message").asText("");
        }
    }

    private final RestClient http;
    private final JsonMapper json = JsonMapper.builder().build();
    private final String secretKey;

    public StripeClient(StripeProperties props) {
        if (props.secretKey() == null || props.secretKey().isBlank()) {
            throw new IllegalStateException(
                    "ridebooking.payments.stripe.secret-key (env STRIPE_SECRET_KEY) is required when ridebooking.payments.provider=stripe");
        }
        this.secretKey = props.secretKey();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(props.connectTimeout()).build());
        factory.setReadTimeout(props.readTimeout());
        this.http = RestClient.builder().baseUrl(props.baseUrl()).requestFactory(factory).build();
    }

    /** POST a form. The idempotency key makes a repeat of the same call return the first result (kept ~24h by Stripe). */
    public Response post(String path, Map<String, String> form, String idempotencyKey) {
        MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
        form.forEach(body::add);
        return http.post().uri(path)
                .headers(h -> {
                    h.setBearerAuth(secretKey);
                    h.set("Idempotency-Key", idempotencyKey);
                })
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(body)
                .exchange((req, res) -> new Response(res.getStatusCode().value(), parse(res.getBody())));
    }

    public Response get(String path) {
        return http.get().uri(path)
                .headers(h -> h.setBearerAuth(secretKey))
                .exchange((req, res) -> new Response(res.getStatusCode().value(), parse(res.getBody())));
    }

    private JsonNode parse(InputStream in) {
        try {
            JsonNode node = json.readTree(in);
            return node == null || node.isMissingNode() ? json.createObjectNode() : node;
        } catch (RuntimeException notJson) { // an empty or non-JSON body (a proxy error page, say): treated as "no details"
            return json.createObjectNode();
        }
    }
}

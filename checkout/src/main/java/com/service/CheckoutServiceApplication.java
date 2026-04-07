package com.service;

import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

public class CheckoutServiceApplication {
    private static final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final String DAPR_HTTP_PORT = System.getenv().getOrDefault("DAPR_HTTP_PORT", "3500");

    public static void main(String[] args) throws InterruptedException, IOException {
        // Invoke HTTPEndpoint instead of order-processor service
        String dapr_url = "http://localhost:" + DAPR_HTTP_PORT + "/v1.0/invoke/external-api/method/get";

        System.out.println("=== Starting HTTPEndpoint invocation test ===");
        System.out.println("Target URL: " + dapr_url);
        System.out.println("HttpClient Version: " + httpClient.version());
        System.out.println();

        for (int i = 1; i <= 5; i++) {
            System.out.println("=== Request #" + i + " ===");

            JSONObject obj = new JSONObject();
            obj.put("requestId", i);
            obj.put("timestamp", System.currentTimeMillis());

            HttpRequest request = HttpRequest.newBuilder()
                    .POST(HttpRequest.BodyPublishers.ofString(obj.toString()))
                    .uri(URI.create(dapr_url))
                    .header("Content-Type", "application/json")
                    .header("X-Test-Header", "test-value-" + i)
                    .build();

            // Log outgoing request headers
            System.out.println("Outgoing Request Headers:");
            request.headers().map().forEach((key, values) -> {
                System.out.println("  " + key + ": " + String.join(", ", values));
            });
            System.out.println();

            try {
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

                System.out.println("Response Status: " + response.statusCode());
                System.out.println("Response Headers:");
                response.headers().map().forEach((key, values) -> {
                    System.out.println("  " + key + ": " + String.join(", ", values));
                });
                System.out.println("Response Body: " + response.body().substring(0, Math.min(200, response.body().length())) + "...");
                System.out.println("Request #" + i + " completed successfully");

            } catch (Exception e) {
                System.err.println("Request #" + i + " failed with error: " + e.getMessage());
                e.printStackTrace();
            }

            System.out.println();
            TimeUnit.MILLISECONDS.sleep(1000);
        }

        System.out.println("=== Test completed ===");
    }
}

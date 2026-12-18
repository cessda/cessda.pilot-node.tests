package eu.cessda.pilotnode.federatedsearch.lenient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** A whole Front Office metrics run, with every request answered by a stand-in HTTP client. */
class FrontOfficeMetricsRunTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path dashboard;

    @Test
    void metric4CountsTheOwnCatalogueWhenTheFederatedSearchFails() throws Exception {
        write("node_registry_summary.json", """
                {"nodes": [{"node_name": "N", "node_pid": "21.T15999/N"},
                           {"node_name": "Peer", "node_pid": "21.T15999/Peer"},
                           {"node_name": "EOSC-Beyond", "node_pid": "21.T15999/EOSC-BEYOND"}]}""");
        write("N/lenient/endpoint_report.json", """
                {"capabilities": [{"capability_type": "Front Office", "endpoint": "https://own.test/"}]}""");
        write("EOSC-Beyond/lenient/endpoint_report.json", """
                {"capabilities": [{"capability_type": "Front Office", "endpoint": "https://sandbox.test/"}]}""");
        write("N/lenient/catalogue_services_report.json", """
                {"services": [{"name": "Data Catalogue"}, {"name": ""}]}""");

        CheckOtherMetrics.run(dashboard, "N", client(500, 0), MAPPER);

        JsonNode report = MAPPER.readTree(dashboard.resolve("N/lenient/front_office_metrics_report.json").toFile());
        JsonNode metric4 = metric(report, 4);
        assertEquals("Available", metric4.path("status").asText());
        assertEquals(1, metric4.path("result_count").asInt());
        assertTrue(metric4.path("note").asText().startsWith("the federated search failed"), metric4.toString());
        assertEquals("Available", metric(report, 6).path("status").asText());
        assertEquals("Error", metric(report, 9).path("status").asText());
        assertEquals("Not visible", metric(report, 5).path("peer_results").get(0).path("status").asText());
    }

    @Test
    void metric9IsAvailableWhenACollectionHasAMatchAndNotVisibleWhenNoneHas() throws Exception {
        write("node_registry_summary.json", """
                {"nodes": [{"node_name": "N", "node_pid": "21.T15999/N"}]}""");

        assertEquals("Available", metric9StatusWith(3));
        assertEquals("Not visible", metric9StatusWith(0));
    }

    private String metric9StatusWith(int found) throws Exception {
        CheckOtherMetrics.run(dashboard, "N", client(200, found), MAPPER);
        return metric(MAPPER.readTree(dashboard.resolve("N/lenient/front_office_metrics_report.json").toFile()), 9)
                .path("status").asText();
    }

    private void write(String file, String json) throws IOException {
        Path path = dashboard.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, json);
    }

    private static JsonNode metric(JsonNode report, int number) {
        for (JsonNode metric : report.path("metrics")) {
            if (metric.path("metric").asInt() == number) {
                return metric;
            }
        }
        throw new AssertionError("no metric " + number);
    }

    /**
     * The node's own Front Office cannot filter by the node's PID but lists a service; the Sandbox finds
     * one result; the Discovery Hub answers for publications with {@code publicationStatus}, and every collection
     * that answers has {@code found} matches.
     */
    @SuppressWarnings("unchecked")
    private static HttpClient client(int publicationStatus, int found) throws Exception {
        HttpClient client = mock(HttpClient.class);
        when(client.send(any(), any())).thenAnswer(call -> {
            HttpRequest request = call.getArgument(0);
            String url = request.uri().toString();
            if (url.startsWith("https://own.test/services?page=")) {
                return response(200, "<a data-e2e=\"service-name\" href=\"/services/1\">Data Catalogue</a>");
            }
            int status = 200;
            String json = "{\"results\": []}";
            if (url.contains("own.test") && url.contains("%2FN")) {
                status = 500;
            } else if (url.startsWith("https://sandbox.test/")) {
                json = "{\"total\": 1}";
            } else if (url.contains("collection=")) {
                status = url.contains("collection=publication") ? publicationStatus : 200;
                json = "{\"numFound\": " + found + "}";
            }
            return response(status, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        });
        return client;
    }

    @SuppressWarnings("unchecked")
    private static <T> HttpResponse<T> response(int status, T body) {
        HttpResponse<T> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }
}

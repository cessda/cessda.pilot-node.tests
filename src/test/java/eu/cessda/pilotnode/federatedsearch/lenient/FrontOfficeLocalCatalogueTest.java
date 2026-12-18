package eu.cessda.pilotnode.federatedsearch.lenient;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * A Node's services can be listed in its own Front Office without being in the federated index; only the
 * Node's own services, matched by name, count.
 */
class FrontOfficeLocalCatalogueTest {

    private static final Set<String> SERVICES = Set.of("CESSDA Data Catalogue", "CESSDA Vocabulary Service");

    private final Map<String, String> pages = new LinkedHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final HttpClient http = HttpClient.newHttpClient();
    private HttpServer server;
    private URI frontOffice;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        frontOffice = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        server.createContext("/services", ex -> {
            String query = ex.getRequestURI().getQuery();
            requests.add(query);
            String page = pages.get(query);
            byte[] body = (page == null ? "not found" : page).getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(page == null ? 404 : 200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static String listing(String... names) {
        StringBuilder html = new StringBuilder("<html><body>");
        for (String name : names) {
            html.append("<h2><a data-e2e=\"service-name\" href=\"/services/")
                    .append(name.replace(' ', '-')).append("/offers\">").append(name).append("</a></h2>");
        }
        return html.append("</body></html>").toString();
    }

    private static CheckOtherMetrics.MetricResult notInFederation() {
        return new CheckOtherMetrics.MetricResult(URI.create("http://example.test/federation"), 200, 0, false,
                "Not visible", null);
    }

    @Test
    void servicesListedInTheOwnCatalogueAreVisible() {
        pages.put("page=1", listing("Someone else's service", "CESSDA Data Catalogue"));
        pages.put("page=2", listing("CESSDA  Vocabulary Service"));

        var result = CheckOtherMetrics.withLocalCatalogue(http, frontOffice, SERVICES, notInFederation());

        assertTrue(result.visible());
        assertEquals("Available", result.status());
        assertEquals(2, result.resultCount());
        assertEquals(frontOffice.resolve("services"), result.queryUrl());
        assertTrue(result.note().contains("2 of 2"), result.note());
    }

    @Test
    void otherServicesDoNotCount() {
        pages.put("page=1", listing("Cessda instrument 1"));
        pages.put("page=2", listing("Cessda instrument 1"));   // a page number past the end repeats the last one

        var result = CheckOtherMetrics.withLocalCatalogue(http, frontOffice, SERVICES, notInFederation());

        assertFalse(result.visible());
        assertEquals("Not visible", result.status());
        assertEquals(List.of("page=1", "page=2"), requests);
        assertTrue(result.note().contains("lists none of its services either"), result.note());
    }

    @Test
    void anUnreadableListingLeavesTheFederatedResult() {
        var result = CheckOtherMetrics.withLocalCatalogue(http, frontOffice, SERVICES, notInFederation());

        assertFalse(result.visible());
        assertTrue(result.note().contains("HTTP 404"), result.note());
    }

    @Test
    void withoutAListOfServicesNothingIsQueried() {
        var result = CheckOtherMetrics.withLocalCatalogue(http, frontOffice, Set.of(), notInFederation());

        assertFalse(result.visible());
        assertTrue(result.note().contains("run the Resource Catalogue check first"), result.note());
        assertTrue(requests.isEmpty());
    }

    @Test
    void aVisibleFederatedResultIsKept() {
        var federated = new CheckOtherMetrics.MetricResult(frontOffice, 200, 3, true, "Available", null);

        assertSame(federated, CheckOtherMetrics.withLocalCatalogue(http, frontOffice, SERVICES, federated));
        assertTrue(requests.isEmpty());
    }

    @Test
    void aLaterPageThatFailsEndsTheListingWithWhatWasFound() {
        pages.put("page=1", listing("CESSDA Data Catalogue"));

        var result = CheckOtherMetrics.withLocalCatalogue(http, frontOffice, SERVICES, notInFederation());

        assertTrue(result.visible());
        assertEquals(1, result.resultCount());
        assertEquals(List.of("page=1", "page=2"), requests);
    }

    @Test
    void aFrontOfficeThatCannotBeReachedIsNoted() {
        server.stop(0);

        var result = CheckOtherMetrics.withLocalCatalogue(http, frontOffice, SERVICES, notInFederation());

        assertFalse(result.visible());
        assertTrue(result.note().contains("could not be read"), result.note());
    }

    @Test
    void anInterruptedReadIsNotedAndKeepsTheThreadInterrupted() throws Exception {
        HttpClient interrupted = mock(HttpClient.class);
        when(interrupted.send(any(), any())).thenThrow(new InterruptedException());

        var result = CheckOtherMetrics.withLocalCatalogue(interrupted, frontOffice, SERVICES, notInFederation());

        assertTrue(Thread.interrupted(), "the interrupt flag is restored (and cleared here)");
        assertTrue(result.note().contains("interrupted"), result.note());
    }
}

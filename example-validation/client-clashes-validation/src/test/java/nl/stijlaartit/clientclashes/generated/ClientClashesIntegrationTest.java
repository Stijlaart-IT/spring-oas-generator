package nl.stijlaartit.clientclashes.generated;

import com.sun.net.httpserver.HttpServer;
import nl.stijlaartit.clientclashes.generated.client.ClashesApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that renamed methods and parameters still send the requests of the spec.
 * <p>
 * Uses the JDK server, because MockWebServer does not accept a GET request with a body.
 */
@Timeout(30)
class ClientClashesIntegrationTest {

    private static final Map<String, String> RESPONSES = Map.of(
            "/accounts/first", "{\"first\":\"a\"}",
            "/accounts/second", "{\"second\":\"b\"}");

    private record ReceivedRequest(String method, String target, String contentType, String body) {
    }

    private final List<ReceivedRequest> requests = new ArrayList<>();
    private HttpServer server;
    private ClashesApi api;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(new ReceivedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            String response = RESPONSES.get(exchange.getRequestURI().getPath());
            if (response == null) {
                exchange.sendResponseHeaders(204, -1);
            } else {
                byte[] body = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();

        RestClient restClient = RestClient.create("http://localhost:" + server.getAddress().getPort());
        api = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build()
                .createClient(ClashesApi.class);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void sendsGetBodyAndOriginalParameterNames() {
        api.findUser("path", "query", "snake", "camel", "param", List.of("a"));
        api.findUserWithQuery("path",
                new ClashesApi.FindUserQueryParams("query", "snake", "camel", "param"),
                List.of("a"));

        ReceivedRequest expected = new ReceivedRequest("GET",
                "/users/path?id=query&user_id=snake&userId=camel&body=param", "application/json", "[\"a\"]");
        assertThat(requests).containsExactly(expected, expected);
    }

    @Test
    void renamedMethodsCallTheirOwnOperation() {
        assertThat(api.getAccount().toString()).contains("first=a");
        assertThat(api.getAccount2().toString()).contains("second=b");
        api.find();
        api.findResponseEntity2();
        api.listTags(List.of("new"));
        api.listTags2(List.of(1));
        api.toString2(true);
        api.notify2();

        assertThat(requests).extracting(ReceivedRequest::target).containsExactly(
                "/accounts/first",
                "/accounts/second",
                "/search",
                "/search/entity",
                "/tags/names?tag=new",
                "/tags/ids?tag=1",
                "/description?verbose=true",
                "/notifications");
    }
}

package nl.stijlaartit.reactive.generated;

import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import nl.stijlaartit.reactive.generated.client.DefaultApi;
import nl.stijlaartit.reactive.generated.client.ItemsApi;
import nl.stijlaartit.reactive.generated.models.Item;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.reactive.function.client.support.WebClientHttpServiceGroupConfigurer;

import java.io.IOException;
import java.io.UncheckedIOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Uses the generated {@code ApiConfiguration} and checks that its service group is backed by a WebClient.
 */
@SpringBootTest
@ActiveProfiles("reactive-config")
class ReactiveConfigIntegrationTest {

    private static final MockWebServer server;

    static {
        try {
            server = new MockWebServer();
            server.start();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @Autowired
    private ItemsApi itemsApi;

    @Autowired
    private DefaultApi defaultApi;

    @DynamicPropertySource
    static void setMockServerUrl(DynamicPropertyRegistry registry) {
        registry.add("MOCKSERVER_URL", () -> "http://" + server.getHostName() + ":" + server.getPort());
    }

    @AfterAll
    static void afterAll() {
        server.close();
    }

    @Test
    void serviceGroupUsesWebClient() throws InterruptedException {
        server.enqueue(new MockResponse.Builder()
                .addHeader("Content-Type", "application/json")
                .body("{\"name\":\"Lamp\"}")
                .build());

        Item created = itemsApi.createItemWithQuery("42",
                ItemsApi.CreateItemQueryParams.builder().dryRun(true).build(), new Item("Lamp")).block();

        assertThat(created).isEqualTo(new Item("Lamp"));
        RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getUrl().encodedPath()).isEqualTo("/stores/42/items");
        assertThat(request.getUrl().encodedQuery()).isEqualTo("dry-run=true");
        // Only set by the WebClient configurer below, so the group must be backed by a WebClient.
        assertThat(request.getHeaders().get("X-Client")).isEqualTo("web-client");
    }

    @Test
    void responseEntityVariantWorksWithTheGeneratedConfiguration() throws InterruptedException {
        server.enqueue(new MockResponse.Builder().code(204).build());

        ResponseEntity<Void> response = defaultApi.getStoresWithQueryResponseEntity(
                DefaultApi.GetStoresQueryParams.builder().city("Utrecht").build()).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        RecordedRequest request = server.takeRequest();
        assertThat(request.getUrl().encodedQuery()).isEqualTo("city=Utrecht");
        assertThat(request.getHeaders().get("X-Client")).isEqualTo("web-client");
    }

    @TestConfiguration
    static class WebClientMarkerConfiguration {

        @Bean
        WebClientHttpServiceGroupConfigurer webClientMarker() {
            return groups -> groups.filterByName("reactive")
                    .forEachClient((group, builder) -> builder.defaultHeader("X-Client", "web-client"));
        }
    }
}

package nl.stijlaartit.reactive.generated;

import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import nl.stijlaartit.reactive.generated.client.DefaultApi;
import nl.stijlaartit.reactive.generated.client.ItemsApi;
import nl.stijlaartit.reactive.generated.models.Item;
import nl.stijlaartit.reactive.generated.models.ItemStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.support.WebClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Calls the reactive clients through a manually created proxy that is backed by a {@link WebClient}.
 */
class ReactiveClientIntegrationTest {

    private static final String ITEMS = "[{\"name\":\"Lamp\"}]";
    private static final String ITEM = "{\"name\":\"Lamp\"}";

    private MockWebServer server;
    private ItemsApi itemsApi;
    private DefaultApi defaultApi;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();

        DefaultFormattingConversionService conversionService = new DefaultFormattingConversionService();
        // An anonymous class, so that the source and target types can be resolved.
        conversionService.addConverter(new Converter<ItemStatus, String>() {
            @Override
            public String convert(ItemStatus status) {
                return status.name().toLowerCase(Locale.ROOT).replace('_', '-');
            }
        });
        WebClient webClient = WebClient.builder()
                .baseUrl("http://" + server.getHostName() + ":" + server.getPort())
                .build();
        HttpServiceProxyFactory factory = HttpServiceProxyFactory.builderFor(WebClientAdapter.create(webClient))
                .conversionService(conversionService)
                .build();
        itemsApi = factory.createClient(ItemsApi.class);
        defaultApi = factory.createClient(DefaultApi.class);
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void monoAndResponseEntityVariantsReturnTheResponse() throws InterruptedException {
        enqueue(ITEM, 2);
        Item body = new Item("Lamp");

        Mono<Item> item = itemsApi.createItem("42", null, null, null, body);
        Mono<ResponseEntity<Item>> entity = itemsApi.createItemResponseEntity("42", null, null, null, body);

        assertThat(server.getRequestCount()).as("Nothing is sent before subscribing").isZero();
        assertThat(item.block()).isEqualTo(body);
        ResponseEntity<Item> response = entity.block();
        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(body);

        assertThat(takeRequests(2)).allSatisfy(request -> {
            assertThat(request.getMethod()).isEqualTo("POST");
            assertThat(request.getUrl().encodedPath()).isEqualTo("/stores/42/items");
            assertThat(request.getBody().utf8()).isEqualTo(ITEM);
        });
    }

    @Test
    void voidOperationsReturnMonoOfVoid() throws InterruptedException {
        server.enqueue(new MockResponse.Builder().code(204).build());
        server.enqueue(new MockResponse.Builder().code(204).build());

        Mono<Void> result = defaultApi.getStores("NL", null);
        Mono<ResponseEntity<Void>> entity = defaultApi.getStoresResponseEntity("NL", null);

        assertThat(result.block()).isNull();
        ResponseEntity<Void> response = entity.block();
        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(takeRequests(2)).allSatisfy(request ->
                assertThat(request.getUrl().encodedQuery()).isEqualTo("country=NL"));
    }

    @Test
    void groupedCallsSendTheSameRequestAsTheFlatCall() throws InterruptedException {
        enqueue(ITEMS, 3);
        var query = ItemsApi.SearchItemsQueryParams.builder()
                .status(ItemStatus.SOLD_OUT)
                .maxResults(10)
                .tag(List.of("new", "sale"))
                .q("a b/c&d=e?f#g+h")
                .build();

        var flat = itemsApi.searchItems("store 42", ItemStatus.SOLD_OUT, 10, List.of("new", "sale"), "id-1",
                "a b/c&d=e?f#g+h").block();
        var grouped = itemsApi.searchItemsWithQuery("store 42", query, "id-1").block();
        var entity = itemsApi.searchItemsWithQueryResponseEntity("store 42", query, "id-1").block();

        assertThat(flat).containsExactly(new Item("Lamp"));
        assertThat(grouped).isEqualTo(flat);
        assertThat(entity).isNotNull();
        assertThat(entity.getBody()).isEqualTo(flat);

        List<RecordedRequest> requests = takeRequests(3);
        RecordedRequest expected = requests.getFirst();
        assertThat(expected.getUrl().encodedPath()).isEqualTo("/stores/store%2042/items");
        assertThat(expected.getUrl().queryParameter("status")).isEqualTo("sold-out");
        assertThat(expected.getUrl().queryParameter("max-results")).isEqualTo("10");
        assertThat(expected.getUrl().queryParameterValues("tag")).containsExactly("new", "sale");
        assertThat(expected.getUrl().queryParameter("q")).isEqualTo("a b/c&d=e?f#g+h");
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.getMethod()).isEqualTo("GET");
            assertThat(request.getUrl()).isEqualTo(expected.getUrl());
            assertThat(request.getHeaders().get("X-Request-Id")).isEqualTo("id-1");
        });
    }

    @Test
    void groupedCallsSendTheRequestBody() throws InterruptedException {
        enqueue(ITEM, 3);
        Item body = new Item("Lamp");
        var query = ItemsApi.CreateItemQueryParams.builder().dryRun(true).build();

        var flat = itemsApi.createItem("42", null, null, true, body).block();
        var grouped = itemsApi.createItemWithQuery("42", query, body).block();
        var entity = itemsApi.createItemWithQueryResponseEntity("42", query, body).block();

        assertThat(grouped).isEqualTo(flat);
        assertThat(entity).isNotNull();
        assertThat(entity.getBody()).isEqualTo(flat);

        List<RecordedRequest> requests = takeRequests(3);
        RecordedRequest expected = requests.getFirst();
        assertThat(expected.getUrl().encodedQuery()).isEqualTo("dry-run=true");
        assertThat(expected.getBody().utf8()).isEqualTo(ITEM);
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.getMethod()).isEqualTo("POST");
            assertThat(request.getUrl()).isEqualTo(expected.getUrl());
            assertThat(request.getBody()).isEqualTo(expected.getBody());
            assertThat(request.getHeaders().get("Content-Type")).isEqualTo("application/json");
        });
    }

    @Test
    void groupedVoidCallsSendTheSameRequestAsTheFlatCall() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            server.enqueue(new MockResponse.Builder().code(204).build());
        }
        var query = DefaultApi.GetStoresQueryParams.builder().country("NL").city("Utrecht").build();

        defaultApi.getStores("NL", "Utrecht").block();
        defaultApi.getStoresWithQuery(query).block();
        ResponseEntity<Void> entity = defaultApi.getStoresWithQueryResponseEntity(query).block();

        assertThat(entity).isNotNull();
        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        List<RecordedRequest> requests = takeRequests(3);
        assertThat(requests).allSatisfy(request ->
                assertThat(request.getUrl()).isEqualTo(requests.getFirst().getUrl()));
        assertThat(requests.getFirst().getUrl().encodedQuery()).isEqualTo("country=NL&city=Utrecht");
    }

    @Test
    void missingQueryObjectFailsBeforeARequestIsSent() {
        assertThatNullPointerException()
                .isThrownBy(() -> itemsApi.searchItemsWithQuery("42", null, "id-1"))
                .withMessage("query");
        assertThatNullPointerException()
                .isThrownBy(() -> itemsApi.searchItemsWithQueryResponseEntity("42", null, "id-1"))
                .withMessage("query");

        assertThat(server.getRequestCount()).isZero();
    }

    private void enqueue(String body, int times) {
        for (int i = 0; i < times; i++) {
            server.enqueue(new MockResponse.Builder()
                    .addHeader("Content-Type", "application/json")
                    .body(body)
                    .build());
        }
    }

    private List<RecordedRequest> takeRequests(int count) throws InterruptedException {
        List<RecordedRequest> requests = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            requests.add(server.takeRequest());
        }
        return requests;
    }
}

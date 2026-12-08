package nl.stijlaartit.queryparams.generated;

import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import nl.stijlaartit.queryparams.generated.client.ItemsApi;
import nl.stijlaartit.queryparams.generated.models.Item;
import nl.stijlaartit.queryparams.generated.models.ItemStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Compares the requests of grouped calls with those of the flat calls, using a manually created proxy.
 */
class QueryParamsObjectIntegrationTest {

    private static final String ITEMS = "[{\"name\":\"Lamp\"}]";
    private static final String ITEM = "{\"name\":\"Lamp\"}";

    private MockWebServer server;
    private ItemsApi itemsApi;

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
        RestClient restClient = RestClient.builder()
                .baseUrl("http://" + server.getHostName() + ":" + server.getPort())
                .build();
        itemsApi = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .conversionService(conversionService)
                .build()
                .createClient(ItemsApi.class);
    }

    @AfterEach
    void tearDown() {
        server.close();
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
                "a b/c&d=e?f#g+h");
        var grouped = itemsApi.searchItemsWithQuery("store 42", query, "id-1");
        var entity = itemsApi.searchItemsWithQueryResponseEntity("store 42", query, "id-1");

        assertThat(grouped).isEqualTo(flat);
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

        var flat = itemsApi.createItem("42", null, null, true, body);
        var grouped = itemsApi.createItemWithQuery("42", query, body);
        var entity = itemsApi.createItemWithQueryResponseEntity("42", query, body);

        assertThat(grouped).isEqualTo(flat);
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
    void unsetOptionalValuesAreOmitted() throws InterruptedException {
        enqueue(ITEMS, 1);
        enqueue(ITEM, 1);

        itemsApi.searchItemsWithQuery("42",
                ItemsApi.SearchItemsQueryParams.builder().status(ItemStatus.AVAILABLE).build(), "id-1");
        itemsApi.createItemWithQuery("42", ItemsApi.CreateItemQueryParams.builder().build(), new Item("Lamp"));

        List<RecordedRequest> requests = takeRequests(2);
        assertThat(requests.getFirst().getUrl().encodedQuery()).isEqualTo("status=available");
        assertThat(requests.getLast().getUrl().encodedQuery()).isNull();
    }

    @Test
    void missingValuesFailBeforeARequestIsSent() {
        assertThatNullPointerException()
                .isThrownBy(() -> ItemsApi.SearchItemsQueryParams.builder().q("lamp").build())
                .withMessage("Missing required query parameter: status");
        assertThatNullPointerException()
                .isThrownBy(() -> new ItemsApi.SearchItemsQueryParams(null, null, null, null))
                .withMessage("Missing required query parameter: status");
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

package nl.stijlaartit.spring.oas.generator.engine;

import nl.stijlaartit.spring.oas.generator.engine.logger.Logger;
import nl.stijlaartit.spring.oas.generator.serialization.ClientWriterConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class QueryParamsObjectGenerationTest {

    private static final Path SPEC = Path.of("../examples/query-params.yml");

    @TempDir
    Path tempDir;

    @Test
    void groupsTheEffectiveQueryParametersOfAnOperation() throws Exception {
        Path sources = generate(new ClientWriterConfig(ClientWriterConfig.IoMode.BLOCKING, true));

        String items = normalized(sources.resolve("com/example/client/ItemsApi.java"));
        // Inherited, overridden, and referenced parameters appear once, with their type and requiredness.
        assertThat(items).containsOnlyOnce("record SearchItemsQueryParams(ItemStatus status, "
                + "@Nullable Integer maxResults, @Nullable List<String> tag, @Nullable String q)");
        assertThat(items).contains("Objects.requireNonNull(status, \"Missing required query parameter: status\");");
        assertThat(items).contains("default List<Item> searchItemsWithQuery(String storeId, "
                + "SearchItemsQueryParams query, String xRequestId)");
        assertThat(items).contains("return searchItems(storeId, query.status(), query.maxResults(), "
                + "query.tag(), xRequestId, query.q());");
        // The path level query parameters make this an operation with two query parameters or more.
        assertThat(items).contains("record CreateItemQueryParams(@Nullable String status, "
                + "@Nullable Integer maxResults, @Nullable Boolean dryRun)");
        assertThat(items).contains("default Item createItemWithQuery(String storeId, CreateItemQueryParams query, "
                + "Item body)");

        // An operation with multiple tags gets its own query object in each interface.
        assertThat(normalized(sources.resolve("com/example/client/SearchApi.java")))
                .containsOnlyOnce("record SearchItemsQueryParams(");

        // An operation without an operationId uses the fallback name.
        assertThat(normalized(sources.resolve("com/example/client/DefaultApi.java")))
                .contains("record GetStoresQueryParams(")
                .contains("default void getStoresWithQuery(GetStoresQueryParams query)");

    }

    @Test
    void generatesNoQueryObjectsByDefault() throws Exception {
        Path sources = generate(ClientWriterConfig.defaultConfig());

        assertThat(normalized(sources.resolve("com/example/client/ItemsApi.java")))
                .doesNotContain("QueryParams")
                .doesNotContain("WithQuery")
                .doesNotContain("default ");
    }

    private Path generate(ClientWriterConfig clientWriterConfig) throws Exception {
        Path output = tempDir.resolve("sources");
        new Generator(Logger.noOp()).generate(new GeneratorConfig(SPEC, output, "com.example")
                .withClientWriterConfig(clientWriterConfig));
        return output;
    }

    private static String normalized(Path source) throws IOException {
        return Files.readString(source).replaceAll("\\s+", " ");
    }
}

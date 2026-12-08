package nl.stijlaartit.spring.oas.generator.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.DefaultApplicationArguments;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeneratorCliApplicationTest {

    private static final String SPEC = """
            openapi: 3.0.3
            info:
              title: Test
              version: 1.0.0
            paths:
              /items:
                get:
                  operationId: searchItems
                  parameters:
                    - name: status
                      in: query
                      schema:
                        type: string
                    - name: max-results
                      in: query
                      schema:
                        type: integer
                  responses:
                    '204':
                      description: No content
            """;

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @CsvSource({
            "'', false",
            "--client-query-params-object, true",
            "--client-query-params-object=true, true",
            "--client-query-params-object=false, false"
    })
    void generatesClientForQueryParamsObjectOption(String option, boolean grouped) throws Exception {
        Path spec = Files.writeString(tempDir.resolve("openapi.yml"), SPEC);
        Path output = tempDir.resolve("out");
        List<String> args = new ArrayList<>(List.of(
                "--openapi-spec", spec.toString(),
                "--output-path", output.toString(),
                "--output-package", "com.example.generated"));
        if (!option.isEmpty()) {
            args.add(option);
        }

        new GeneratorCliApplication().run(new DefaultApplicationArguments(args.toArray(String[]::new)));

        String source = Files.readString(output.resolve("com/example/generated/client/DefaultApi.java"));
        assertEquals(grouped, source.contains("record SearchItemsQueryParams("));
        assertEquals(grouped, source.contains("searchItemsWithQueryResponseEntity("));
    }

    @ParameterizedTest
    @ValueSource(strings = {"yes", "1", "", "tru"})
    void rejectsInvalidQueryParamsObjectValue(String value) {
        Map<String, List<String>> options = GeneratorCliApplication.parseNamedOptions(new String[]{
                "--client-query-params-object=" + value
        });

        assertEquals(Optional.empty(),
                GeneratorCliApplication.parseStrictBooleanFlag(options, "client-query-params-object"));
    }

    @Test
    void parsesSpringConfigServiceGroupNameOption() {
        Map<String, List<String>> options = GeneratorCliApplication.parseNamedOptions(new String[]{
                "--openapi-spec", "spec.yml",
                "--output-path", "out",
                "--output-package", "com.example.generated",
                "--spring-config-service-group-name", "petstore"
        });

        assertEquals("petstore",
                GeneratorCliApplication.getSingleValue(options, "spring-config-service-group-name").orElseThrow());
    }

    @Test
    void keepsSpringConfigServiceGroupNameOptionalWhenAbsent() {
        Map<String, List<String>> options = GeneratorCliApplication.parseNamedOptions(new String[]{
                "--openapi-spec", "spec.yml",
                "--output-path", "out",
                "--output-package", "com.example.generated"
        });

        assertTrue(GeneratorCliApplication.getSingleValue(options, "spring-config-service-group-name").isEmpty());
    }
}

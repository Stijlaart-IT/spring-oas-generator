package nl.stijlaartit.spring.oas.generator.maven;

import org.apache.maven.model.Build;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GenerateMojoTest {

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

    @Test
    void generatesNoQueryParamsObjectWhenClientConfigurationIsOmitted() throws Exception {
        GenerateMojo mojo = mojo();

        mojo.execute();

        assertFalse(generatedClient().contains("QueryParams"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void generatesQueryParamsObjectWhenEnabled(boolean enabled) throws Exception {
        ClientConfiguration clientConfiguration = new ClientConfiguration();
        setField(clientConfiguration, "queryParamsObject", enabled);
        GenerateMojo mojo = mojo();
        setField(mojo, "client", clientConfiguration);

        mojo.execute();

        assertEquals(enabled, generatedClient().contains("record SearchItemsQueryParams("));
    }

    @Test
    void generatesBlockingClientWhenClientConfigurationIsOmitted() throws Exception {
        mojo().execute();

        assertTrue(generatedClient().contains("void searchItems("));
        assertFalse(generatedClient().contains("Mono"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"reactive", "REACTIVE"})
    void generatesReactiveClientWhenEnabled(String ioMode) throws Exception {
        ClientConfiguration clientConfiguration = new ClientConfiguration();
        setField(clientConfiguration, "ioMode", ioMode);
        GenerateMojo mojo = mojo();
        setField(mojo, "client", clientConfiguration);

        mojo.execute();

        assertTrue(generatedClient().contains("Mono<Void> searchItems("));
        assertTrue(generatedClient().contains("Mono<ResponseEntity<Void>> searchItemsResponseEntity("));
    }

    @Test
    void throwsForInvalidIoMode() throws Exception {
        ClientConfiguration clientConfiguration = new ClientConfiguration();
        setField(clientConfiguration, "ioMode", "async");
        GenerateMojo mojo = mojo();
        setField(mojo, "client", clientConfiguration);

        MojoExecutionException exception = assertThrows(MojoExecutionException.class, mojo::execute);

        assertEquals("Invalid client.ioMode: async. Allowed values: blocking, reactive.",
                exception.getCause().getMessage());
    }

    @Test
    void throwsWhenSpringConfigIsConfiguredWithoutServiceGroupName() throws Exception {
        Path tempDir = Files.createTempDirectory("spring-oas-generator-mojo-test");
        Path spec = tempDir.resolve("openapi.yml");
        Files.writeString(spec, "openapi: 3.0.3\ninfo:\n  title: Test\n  version: 1.0.0\npaths: {}\n");

        MavenProject project = new MavenProject();
        Build build = new Build();
        build.setDirectory(tempDir.resolve("target").toString());
        project.setBuild(build);

        SpringConfigConfiguration springConfigConfiguration = new SpringConfigConfiguration();
        setField(springConfigConfiguration, "serviceGroupName", "  ");

        GenerateMojo mojo = new GenerateMojo();
        setField(mojo, "openapiSpec", spec.toFile());
        setField(mojo, "outputPackage", "com.example.generated");
        setField(mojo, "project", project);
        setField(mojo, "springConfig", springConfigConfiguration);

        assertThrows(MojoExecutionException.class, mojo::execute);
    }

    private static void setField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    private GenerateMojo mojo() throws Exception {
        Path spec = Files.writeString(tempDir.resolve("openapi.yml"), SPEC);
        MavenProject project = new MavenProject();
        Build build = new Build();
        build.setDirectory(tempDir.resolve("target").toString());
        project.setBuild(build);

        GenerateMojo mojo = new GenerateMojo();
        setField(mojo, "openapiSpec", spec.toFile());
        setField(mojo, "outputPackage", "com.example.generated");
        setField(mojo, "project", project);
        return mojo;
    }

    private String generatedClient() throws IOException {
        return Files.readString(
                tempDir.resolve("target/generated-sources/com/example/generated/client/DefaultApi.java"));
    }
}

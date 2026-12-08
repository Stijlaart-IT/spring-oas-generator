package nl.stijlaartit.spring.oas.generator.maven;

import org.apache.maven.plugins.annotations.Parameter;

public final class ClientConfiguration {
    @Parameter
    private boolean queryParamsObject = false;

    @Parameter
    private String ioMode = "blocking";

    public boolean queryParamsObject() {
        return queryParamsObject;
    }

    public String ioMode() {
        return ioMode;
    }
}

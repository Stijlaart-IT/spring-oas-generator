package nl.stijlaartit.spring.oas.generator.serialization;

public record ClientWriterConfig(IoMode ioMode, boolean queryParamsObject) {

    public ClientWriterConfig(IoMode ioMode) {
        this(ioMode, false);
    }

    public static ClientWriterConfig defaultConfig() {
        return new ClientWriterConfig(IoMode.BLOCKING);
    }

    public enum IoMode {
        BLOCKING,
        REACTIVE
    }
}

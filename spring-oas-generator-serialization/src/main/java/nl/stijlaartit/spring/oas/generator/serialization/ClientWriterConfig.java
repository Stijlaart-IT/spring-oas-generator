package nl.stijlaartit.spring.oas.generator.serialization;

import java.util.Locale;
import java.util.Optional;

public record ClientWriterConfig(IoMode ioMode, boolean queryParamsObject) {

    public ClientWriterConfig(IoMode ioMode) {
        this(ioMode, false);
    }

    public static ClientWriterConfig defaultConfig() {
        return new ClientWriterConfig(IoMode.BLOCKING);
    }

    public enum IoMode {
        BLOCKING,
        REACTIVE;

        public static Optional<IoMode> parse(String value) {
            if (value == null) {
                return Optional.empty();
            }
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "blocking" -> Optional.of(BLOCKING);
                case "reactive" -> Optional.of(REACTIVE);
                default -> Optional.empty();
            };
        }
    }
}

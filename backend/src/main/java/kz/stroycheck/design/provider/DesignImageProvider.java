package kz.stroycheck.design.provider;

/**
 * Image-to-image model behind the design generation (TZ-9, p. 4.6). Implementations throw
 * {@link DesignGenerationException} for every failure.
 */
public interface DesignImageProvider {

    /** Redraws the room of the photo according to the prompt. */
    GeneratedImage generate(SourceImage source, String prompt);

    /** Provider id: the value of {@code stroycheck.design.providers.*} and the {@code provider} column. */
    String id();

    /** Model name, saved in the generation. */
    String model();

    /** The longest one call may take: the worker starts a retry only if it fits before the watchdog limit. */
    default java.time.Duration timeout() {
        return java.time.Duration.ofSeconds(60);
    }
}

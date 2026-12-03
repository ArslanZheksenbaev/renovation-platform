package kz.stroycheck.design.provider;

public record GeneratedImage(byte[] bytes, String contentType) {

    /** File extension for the object key. */
    public String extension() {
        return switch (contentType == null ? "" : contentType) {
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            default -> "jpg";
        };
    }
}

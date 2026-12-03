package kz.stroycheck.design.provider;

/** The normalized room photo (JPEG without metadata). */
public record SourceImage(byte[] bytes, String contentType, int width, int height) {}

package kz.stroycheck.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.List;

public record SendMessageRequest(
        @NotBlank(message = "Message cannot be empty") String message, List<String> attachmentUrls) {}

package kz.stroycheck.design.entity;

import lombok.Getter;

/** Reasons of a FAILED generation ({@code error_code}); the message is shown to the user, without provider details. */
@Getter
public enum DesignFailureCode {
    PROMPT_REJECTED("Пожелания не относятся к дизайну интерьера или нарушают правила сервиса"),
    CONTENT_REJECTED("Не удалось обработать это фото: сработала модерация. Попробуйте другое фото"),
    LLM_UNAVAILABLE("Не удалось обработать пожелания, сервис временно недоступен. Попробуйте позже"),
    PROVIDER_UNAVAILABLE("Сервис генерации изображений временно недоступен. Попробуйте позже"),
    TIMEOUT("Генерация заняла слишком много времени. Попробуйте ещё раз"),
    INTERNAL("Внутренняя ошибка. Попробуйте ещё раз");

    private final String userMessage;

    DesignFailureCode(String userMessage) {
        this.userMessage = userMessage;
    }
}

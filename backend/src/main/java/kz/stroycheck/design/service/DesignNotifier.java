package kz.stroycheck.design.service;

import kz.stroycheck.design.entity.DesignGeneration;
import kz.stroycheck.entity.NotificationState;
import kz.stroycheck.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** In-app and push notifications about the end of a generation (TZ-9, p. 4.8). Never throws. */
@Slf4j
@Service
@RequiredArgsConstructor
public class DesignNotifier {

    private final NotificationService notificationService;
    private final DesignStyleService styleService;

    public void notifyDone(DesignGeneration generation) {
        try {
            notificationService.send(
                    generation.getUserId(),
                    NotificationState.DESIGN,
                    "Дизайн готов",
                    "Стиль «" + styleName(generation.getStyleCode()) + "» — посмотрите результат",
                    link(generation));
        } catch (Exception e) {
            log.error("Cannot notify about the finished design {}", generation.getId(), e);
        }
    }

    public void notifyFailed(DesignGeneration generation) {
        try {
            String reason = generation.getErrorMessage() == null
                    ? ""
                    : generation.getErrorMessage().trim();
            while (reason.endsWith(".")) {
                reason = reason.substring(0, reason.length() - 1);
            }
            notificationService.send(
                    generation.getUserId(),
                    NotificationState.DESIGN,
                    "Не удалось сгенерировать дизайн",
                    (reason.isEmpty() ? "" : reason + ". ") + "Попытка не списана с лимита",
                    link(generation));
        } catch (Exception e) {
            log.error("Cannot notify about the failed design {}", generation.getId(), e);
        }
    }

    private static String link(DesignGeneration generation) {
        return "/design/" + generation.getId();
    }

    private String styleName(String code) {
        try {
            return styleService.getStyle(code).getNameRu();
        } catch (RuntimeException e) {
            return code;
        }
    }
}

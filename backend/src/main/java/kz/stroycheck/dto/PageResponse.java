package kz.stroycheck.dto;

import java.util.List;

/**
 * Paginated response wrapper.
 *
 * @param items list of items for the current page
 * @param total total number of items across all pages
 * @param page  current page number (0-indexed)
 * @param size  page size
 * @param <T>   item type
 */
public record PageResponse<T>(List<T> items, long total, int page, int size) {
    public static <T> PageResponse<T> of(List<T> items, long total, int page, int size) {
        return new PageResponse<>(items, total, page, size);
    }
}

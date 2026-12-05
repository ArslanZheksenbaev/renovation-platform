package kz.stroycheck.util;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * Utility for safe pagination parameters mapping.
 * Caps the request size to prevent Denial of Service via huge page sizes.
 */
public final class PageUtils {

    private static final int MAX_PAGE_SIZE = 100;

    private PageUtils() {
        // utility class
    }

    /**
     * Create a page request with capped/validated page and size.
     */
    public static PageRequest createPageRequest(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        return PageRequest.of(safePage, safeSize);
    }

    /**
     * Create a page request with capped/validated page, size, and sorting.
     */
    public static PageRequest createPageRequest(int page, int size, Sort sort) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        return PageRequest.of(safePage, safeSize, sort);
    }
}

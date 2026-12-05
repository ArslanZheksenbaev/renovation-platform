package kz.stroycheck.security;

import java.util.UUID;
import kz.stroycheck.entity.Order;
import kz.stroycheck.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Shared component to verify user authorization/ownership on a given order.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OrderAccessChecker {

    private final SecurityUtils securityUtils;

    /**
     * Verifies if the user is a customer or the assigned brigade for the order, or an ADMIN.
     * Throws ForbiddenException if they do not have access.
     */
    public void checkAccess(Order order, UUID userId) {
        if (order == null) {
            throw new IllegalArgumentException("Order cannot be null");
        }

        try {
            if ("ADMIN".equals(securityUtils.getCurrentUserRole())) {
                return;
            }
        } catch (Exception e) {
            log.warn("Couldn't get the role of the current user. Switching to standard checks", e);
        }

        boolean isCustomer = order.getCustomer().getId().equals(userId);
        boolean isBrigade =
                order.getBrigade() != null && order.getBrigade().getId().equals(userId);
        if (!isCustomer && !isBrigade) {
            throw new ForbiddenException("Access denied — you are not a party to this order");
        }
    }
}

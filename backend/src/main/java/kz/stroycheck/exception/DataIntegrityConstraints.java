package kz.stroycheck.exception;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Extracts the name of the violated database constraint from a {@link DataIntegrityViolationException}.
 */
public final class DataIntegrityConstraints {

    private static final Pattern IN_MESSAGE = Pattern.compile("constraint \"?([A-Za-z0-9_]+)\"?");

    private DataIntegrityConstraints() {}

    /** Lower-cased constraint (index) name, taken from Hibernate or, failing that, from the driver message. */
    public static Optional<String> violatedConstraint(DataIntegrityViolationException ex) {
        for (Throwable t = ex; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConstraintViolationException cve
                    && cve.getConstraintName() != null
                    && !cve.getConstraintName().isBlank()) {
                return Optional.of(normalize(cve.getConstraintName()));
            }
        }
        String message = ex.getMostSpecificCause().getMessage();
        if (message != null) {
            Matcher m = IN_MESSAGE.matcher(message);
            if (m.find()) {
                return Optional.of(normalize(m.group(1)));
            }
        }
        return Optional.empty();
    }

    private static String normalize(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        return dot >= 0 ? n.substring(dot + 1) : n;
    }
}

package kz.stroycheck.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * JPA converter for PostgreSQL TEXT[] array type.
 */
@Converter
public class StringArrayConverter implements AttributeConverter<List<String>, String> {

    @Override
    public String convertToDatabaseColumn(List<String> attribute) {
        if (attribute == null || attribute.isEmpty()) {
            return "{}";
        }
        return "{"
                + attribute.stream()
                        .map(s -> "\"" + s.replace("\"", "\\\"") + "\"")
                        .collect(Collectors.joining(",")) + "}";
    }

    @Override
    public List<String> convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.equals("{}") || dbData.isEmpty()) {
            return Collections.emptyList();
        }
        String cleaned = dbData.substring(1, dbData.length() - 1);
        if (cleaned.isEmpty()) {
            return Collections.emptyList();
        }
        return Arrays.stream(cleaned.split(","))
                .map(s -> s.trim().replaceAll("^\"|\"$", ""))
                .collect(Collectors.toList());
    }
}

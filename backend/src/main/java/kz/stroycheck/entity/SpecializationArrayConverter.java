package kz.stroycheck.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * JPA converter for PostgreSQL specialization[] array type.
 */
@Converter
public class SpecializationArrayConverter implements AttributeConverter<List<Specialization>, String> {

    @Override
    public String convertToDatabaseColumn(List<Specialization> attribute) {
        if (attribute == null || attribute.isEmpty()) {
            return "{}";
        }
        return "{" + attribute.stream().map(Enum::name).collect(Collectors.joining(",")) + "}";
    }

    @Override
    public List<Specialization> convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.equals("{}") || dbData.isEmpty()) {
            return Collections.emptyList();
        }
        String cleaned = dbData.replaceAll("[{}]", "");
        return Arrays.stream(cleaned.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Specialization::valueOf)
                .collect(Collectors.toList());
    }
}

package kz.stroycheck.dto;

import jakarta.validation.constraints.Pattern;

/**
 * Brigade payment requisites. Also used as the update request for {@code PUT /brigades/me/requisites}.
 */
public record BrigadeRequisitesDto(
        @Pattern(regexp = "^\\+7\\d{10}$", message = "Kaspi phone must be in +7XXXXXXXXXX format") String kaspiPhone,
        @Pattern(regexp = "^KZ[0-9A-Z]{18}$", message = "IBAN must be in format KZ + 18 characters") String iban) {}

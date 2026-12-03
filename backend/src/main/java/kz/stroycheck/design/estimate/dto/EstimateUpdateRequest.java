package kz.stroycheck.design.estimate.dto;

/** Body of {@code PUT /generations/{id}/estimate}; the whole body may be missing. */
public record EstimateUpdateRequest(EstimateParamsRequest params, Long version) {}

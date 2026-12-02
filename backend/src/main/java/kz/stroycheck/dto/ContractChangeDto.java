package kz.stroycheck.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.entity.ContractChangeAction;
import kz.stroycheck.entity.ContractParty;

/** A record of the contract history. */
public record ContractChangeDto(
        UUID id,
        Integer revision,
        UUID authorId,
        ContractParty authorRole,
        ContractChangeAction action,
        List<Map<String, String>> changes,
        String comment,
        OffsetDateTime createdAt) {}

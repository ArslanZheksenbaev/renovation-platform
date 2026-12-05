package kz.stroycheck.entity;

/** Kind of a record in the contract history ({@code contract_changes}). */
public enum ContractChangeAction {
    CREATED,
    EDITED,
    APPROVED,
    REOPENED,
    SIGNED
}

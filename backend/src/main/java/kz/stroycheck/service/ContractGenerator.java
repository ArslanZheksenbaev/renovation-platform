package kz.stroycheck.service;

import kz.stroycheck.entity.Contract;

public interface ContractGenerator {
    byte[] generateContractPdf(Contract contract);
}

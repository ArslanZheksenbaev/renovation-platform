package kz.stroycheck.service;

import java.util.List;
import kz.stroycheck.dto.ParsedMilestoneDto;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ContractParserService {

    public List<ParsedMilestoneDto> parseContract(MultipartFile file) {
        return List.of();
    }
}

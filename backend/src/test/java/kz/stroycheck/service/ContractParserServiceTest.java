package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.List;
import kz.stroycheck.dto.ParsedMilestoneDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class ContractParserServiceTest {

    @InjectMocks
    private ContractParserService contractParserService;

    @Test
    void parseContract_ReturnsEmptyList() {
        // Arrange
        MultipartFile mockFile = mock(MultipartFile.class);

        // Act
        List<ParsedMilestoneDto> result = contractParserService.parseContract(mockFile);

        // Assert
        assertTrue(result.isEmpty());
    }
}

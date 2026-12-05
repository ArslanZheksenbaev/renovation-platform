package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import kz.stroycheck.config.SmsConfig;
import kz.stroycheck.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
class SmscKzSmsServiceTest {

    @Mock
    private SmsConfig smsConfig;

    @Mock
    private RestTemplate restTemplate;

    @InjectMocks
    private SmscKzSmsService smscKzSmsService;

    @BeforeEach
    void setUp() {
        SmsConfig.Smsc smsc = new SmsConfig.Smsc();
        smsc.setBaseUrl("https://smsc.kz/sys/send.php");
        smsc.setLogin("login");
        smsc.setPassword("pass");
        smsc.setSender("sender");

        when(smsConfig.getSmsc()).thenReturn(smsc);

        ReflectionTestUtils.setField(smscKzSmsService, "restTemplate", restTemplate);
    }

    @Test
    void sendVerificationCode_Success() {
        ResponseEntity<String> responseEntity = new ResponseEntity<>("OK", HttpStatus.OK);
        when(restTemplate.getForEntity(anyString(), eq(String.class))).thenReturn(responseEntity);

        assertDoesNotThrow(() -> smscKzSmsService.sendVerificationCode("+77001234567", "123456"));
    }

    @Test
    void sendVerificationCode_SmscError() {
        ResponseEntity<String> responseEntity = new ResponseEntity<>("ERROR 1", HttpStatus.OK);
        when(restTemplate.getForEntity(anyString(), eq(String.class))).thenReturn(responseEntity);

        assertThrows(BusinessException.class, () -> smscKzSmsService.sendVerificationCode("+77001234567", "123456"));
    }

    @Test
    void sendVerificationCode_HttpError() {
        ResponseEntity<String> responseEntity =
                new ResponseEntity<>("Internal Server Error", HttpStatus.INTERNAL_SERVER_ERROR);
        when(restTemplate.getForEntity(anyString(), eq(String.class))).thenReturn(responseEntity);

        assertThrows(BusinessException.class, () -> smscKzSmsService.sendVerificationCode("+77001234567", "123456"));
    }

    @Test
    void sendVerificationCode_Exception() {
        when(restTemplate.getForEntity(anyString(), eq(String.class))).thenThrow(new RuntimeException("Network Error"));

        assertThrows(BusinessException.class, () -> smscKzSmsService.sendVerificationCode("+77001234567", "123456"));
    }
}

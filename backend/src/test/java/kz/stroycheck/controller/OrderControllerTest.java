package kz.stroycheck.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.dto.AssignBrigadeRequest;
import kz.stroycheck.dto.CancelOrderRequest;
import kz.stroycheck.dto.CreateOrderRequest;
import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.dto.OrderListDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.ParsedMilestoneDto;
import kz.stroycheck.dto.UpdateOrderRequest;
import kz.stroycheck.entity.OrderStatus;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.ContractParserService;
import kz.stroycheck.service.OrderService;
import kz.stroycheck.service.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = OrderController.class)
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private OrderService orderService;

    @MockBean
    private ContractParserService contractParserService;

    @MockBean
    private StorageService storageService;

    @MockBean
    private MinioConfig minioConfig;

    @MockBean
    private SecurityUtils securityUtils;

    @MockBean
    private kz.stroycheck.security.JwtService jwtService;

    @MockBean
    private kz.stroycheck.security.JwtAuthFilter jwtAuthFilter;

    private UUID userId;
    private UUID orderId;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        orderId = UUID.randomUUID();
        when(securityUtils.getCurrentUserId()).thenReturn(userId);
    }

    private OrderDto dummyOrderDto(OrderStatus status) {
        return new OrderDto(
                orderId, userId, "Cust", null, null, "T", "D", "A", "C", 100L, status, null, null, null, null,
                List.of(), 1, List.of(), null, null, null);
    }

    @Test
    void createOrder_ShouldReturnCreated() throws Exception {
        CreateOrderRequest request = new CreateOrderRequest("Title", "Desc", "Addr", "City", 100L, null);
        OrderDto mockDto = dummyOrderDto(OrderStatus.DRAFT);
        when(orderService.createOrder(eq(userId), any())).thenReturn(mockDto);

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(orderId.toString()));
    }

    @Test
    void listOrders_ShouldReturnPage() throws Exception {
        PageResponse<OrderListDto> page = new PageResponse<>(List.of(), 0, 0, 10);
        when(securityUtils.getCurrentUserRole()).thenReturn("CUSTOMER");
        when(orderService.listOrders(eq(userId), eq("CUSTOMER"), any(), eq(0), eq(20)))
                .thenReturn(page);

        mockMvc.perform(get("/api/v1/orders")).andExpect(status().isOk());
    }

    @Test
    void getOrder_ShouldReturnOk() throws Exception {
        OrderDto mockDto = dummyOrderDto(OrderStatus.DRAFT);
        when(orderService.getOrderById(orderId, userId)).thenReturn(mockDto);

        mockMvc.perform(get("/api/v1/orders/{id}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(orderId.toString()));
    }

    @Test
    void updateOrder_ShouldReturnOk() throws Exception {
        UpdateOrderRequest request = new UpdateOrderRequest("New Title", "New Desc", "Addr", "City", 100L, null);
        OrderDto mockDto = dummyOrderDto(OrderStatus.DRAFT);
        when(orderService.updateOrder(eq(orderId), eq(userId), any())).thenReturn(mockDto);

        mockMvc.perform(put("/api/v1/orders/{id}", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
    }

    @Test
    void deleteOrder_ShouldReturnOk() throws Exception {
        mockMvc.perform(delete("/api/v1/orders/{id}", orderId)).andExpect(status().isOk());
        verify(orderService).deleteOrder(orderId, userId);
    }

    @Test
    void assignBrigade_ShouldReturnOk() throws Exception {
        AssignBrigadeRequest request = new AssignBrigadeRequest(UUID.randomUUID());
        OrderDto mockDto = dummyOrderDto(OrderStatus.PENDING_BRIGADE);
        when(orderService.assignBrigade(eq(orderId), eq(userId), any())).thenReturn(mockDto);

        mockMvc.perform(post("/api/v1/orders/{id}/assign-brigade", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
    }

    @Test
    void acceptOrder_ShouldReturnOk() throws Exception {
        OrderDto mockDto = dummyOrderDto(OrderStatus.ACTIVE);
        when(orderService.acceptOrder(orderId, userId, 2)).thenReturn(mockDto);

        mockMvc.perform(post("/api/v1/orders/{id}/accept", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"milestonesRevision\":2}"))
                .andExpect(status().isOk());
    }

    @Test
    void acceptOrder_WithoutRevision_ShouldReturnBadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/orders/{id}/accept", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectOrder_ShouldReturnOk() throws Exception {
        OrderDto mockDto = dummyOrderDto(OrderStatus.DRAFT);
        when(orderService.rejectOrder(orderId, userId)).thenReturn(mockDto);

        mockMvc.perform(post("/api/v1/orders/{id}/reject", orderId)).andExpect(status().isOk());
    }

    @Test
    void cancelOrder_ShouldReturnOk() throws Exception {
        CancelOrderRequest request = new CancelOrderRequest("Changed mind");
        OrderDto mockDto = dummyOrderDto(OrderStatus.CANCELLED);
        when(orderService.cancelOrder(eq(orderId), eq(userId), any())).thenReturn(mockDto);

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
    }

    @Test
    void uploadContract_ShouldReturnOk() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "test.pdf", "application/pdf", "content".getBytes());
        MinioConfig.Buckets buckets = new MinioConfig.Buckets();
        buckets.setDocuments("docs");
        when(minioConfig.getBuckets()).thenReturn(buckets);
        when(storageService.upload(anyString(), any(), anyString())).thenReturn("key");
        when(storageService.getPresignedUrl(anyString(), anyString())).thenReturn("http://url");

        OrderDto mockDto = dummyOrderDto(OrderStatus.DRAFT);
        when(orderService.setContractUrl(orderId, userId, "http://url")).thenReturn(mockDto);

        mockMvc.perform(multipart("/api/v1/orders/{id}/contract", orderId).file(file))
                .andExpect(status().isOk());
    }

    @Test
    void parseContract_ShouldReturnOk() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "test.pdf", "application/pdf", "content".getBytes());
        when(contractParserService.parseContract(any()))
                .thenReturn(
                        List.of(new ParsedMilestoneDto("Title", "Desc", 1000L, BigDecimal.TEN, 1, LocalDate.now())));

        mockMvc.perform(multipart("/api/v1/orders/{id}/parse-contract", orderId).file(file))
                .andExpect(status().isOk());
    }
}

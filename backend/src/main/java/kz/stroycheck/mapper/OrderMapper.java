package kz.stroycheck.mapper;

import kz.stroycheck.dto.OrderDto;
import kz.stroycheck.dto.OrderListDto;
import kz.stroycheck.entity.Order;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * MapStruct mapper for Order entities.
 * Uses MilestoneMapper for mapping nested milestones.
 */
@Mapper(componentModel = "spring", uses = MilestoneMapper.class)
public interface OrderMapper {

    @Mapping(target = "customerId", source = "customer.id")
    @Mapping(target = "customerName", source = "customer.fullName")
    @Mapping(target = "brigadeId", source = "brigade.id")
    @Mapping(target = "brigadeName", source = "brigade.fullName")
    @Mapping(target = "milestones", source = "milestones")
    @Mapping(target = "responsesCount", ignore = true)
    OrderDto toDto(Order order);

    @Mapping(target = "customerName", source = "customer.fullName")
    @Mapping(target = "brigadeName", source = "brigade.fullName")
    @Mapping(target = "unreadMessages", ignore = true)
    @Mapping(target = "responsesCount", ignore = true)
    OrderListDto toListDto(Order order);
}

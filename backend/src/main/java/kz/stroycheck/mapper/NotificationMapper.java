package kz.stroycheck.mapper;

import kz.stroycheck.dto.NotificationDto;
import kz.stroycheck.entity.Notification;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface NotificationMapper {
    @org.mapstruct.Mapping(target = "isRead", source = "read")
    NotificationDto toDto(Notification notification);
}

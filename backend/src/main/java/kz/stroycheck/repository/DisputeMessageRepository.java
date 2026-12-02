package kz.stroycheck.repository;

import java.util.UUID;
import kz.stroycheck.entity.DisputeMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DisputeMessageRepository extends JpaRepository<DisputeMessage, UUID> {}

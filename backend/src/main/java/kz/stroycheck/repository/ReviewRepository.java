package kz.stroycheck.repository;

import java.util.UUID;
import kz.stroycheck.entity.Review;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ReviewRepository extends JpaRepository<Review, UUID> {
    Page<Review> findByRevieweeId(UUID revieweeId, PageRequest pageRequest);

    long countByRevieweeId(UUID revieweeId);

    boolean existsByOrderIdAndReviewerId(UUID orderId, UUID reviewerId);

    @org.springframework.data.jpa.repository.Query(
            "SELECT AVG(r.rating) FROM Review r WHERE r.reviewee.id = :revieweeId")
    Double findAverageRatingByRevieweeId(UUID revieweeId);
}

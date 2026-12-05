package kz.stroycheck.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.*;

/**
 * Media attachment for a milestone — photos, videos, or documents
 * uploaded by the brigade as proof of work completion.
 */
@Entity
@Table(name = "milestone_media")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MilestoneMedia {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "milestone_id", nullable = false)
    private Milestone milestone;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by", nullable = false)
    private User uploadedBy;

    @Column(name = "file_url", nullable = false, columnDefinition = "TEXT")
    private String fileUrl;

    @Column(name = "file_key", nullable = false, columnDefinition = "TEXT")
    private String fileKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "media_type", nullable = false)
    private MediaType mediaType;

    @Column(name = "file_size_bytes")
    private Long fileSizeBytes;

    /** Criterion this photo proves (required for criteria with photo_required). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "criterion_id")
    private MilestoneCriterion criterion;

    /** SHA-256 of the uploaded file (hex). */
    @Column(name = "sha256", length = 64)
    private String sha256;

    /** EXIF DateTimeOriginal (interpreted as Asia/Almaty), null if the file has no EXIF date. */
    @Column(name = "exif_taken_at")
    private OffsetDateTime exifTakenAt;

    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }
    }
}

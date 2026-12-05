package kz.stroycheck.design.estimate.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Current price of a parser category, KZT per m2 of the finished surface (TZ-10, p. 4.4). */
@Entity
@Table(name = "estimate_parser_prices")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EstimateParserPrice {

    @Id
    @Column(name = "parser_category", length = 32)
    private String parserCategory;

    @Column(name = "median", nullable = false, precision = 12, scale = 2)
    private BigDecimal median;

    @Column(name = "min", nullable = false, precision = 12, scale = 2)
    private BigDecimal min;

    @Column(name = "max", nullable = false, precision = 12, scale = 2)
    private BigDecimal max;

    @Column(name = "n_sources", nullable = false)
    private int nSources;

    @Column(name = "n_products", nullable = false)
    private int nProducts;

    /** Median of every shop: the key is the shop. */
    @Builder.Default
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "per_site_median", nullable = false, columnDefinition = "jsonb")
    private Map<String, BigDecimal> perSiteMedian = Map.of();

    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "collected_at", nullable = false)
    private OffsetDateTime collectedAt;

    /** Moves only when a price changes: the estimates calculated before it are outdated. */
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;
}

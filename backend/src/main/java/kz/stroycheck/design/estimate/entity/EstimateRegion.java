package kz.stroycheck.design.estimate.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import lombok.*;

/** Price coefficients of a city; the row {@code *} is "other cities" (TZ-10, p. 4.7). */
@Entity
@Table(name = "estimate_regions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EstimateRegion {

    public static final String OTHER = "*";

    @Id
    @Column(name = "city", length = 100)
    private String city;

    @Column(name = "materials_coef", nullable = false, precision = 4, scale = 2)
    private BigDecimal materialsCoef;

    @Column(name = "works_coef", nullable = false, precision = 4, scale = 2)
    private BigDecimal worksCoef;
}

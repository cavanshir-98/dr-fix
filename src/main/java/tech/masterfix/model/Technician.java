package tech.masterfix.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "technicians")
public class Technician {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String fullName;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String phone;

    @Column(nullable = false)
    private String passwordHash;

    /** Home / base ZIP code the technician works out of. */
    @Column(nullable = false)
    private String baseZipCode;

    /** Extra ZIP codes the technician always covers (comma separated). */
    @Column(length = 1000)
    private String serviceZipCodes;

    /** Max distance (miles) from the technician's location for open jobs. */
    @Column(nullable = false)
    private Integer serviceRadiusMiles = 25;

    /** Percentage of the job amount paid to the technician. */
    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal commissionPercent = new BigDecimal("50.00");

    /** Comma separated appliance types; empty = all. */
    @Column(length = 1000)
    private String skills;

    @Column(nullable = false)
    private boolean active = true;

    /**
     * PENDING (applied via the website, waiting for the manager), APPROVED, REJECTED.
     * Null = created before applications existed -> treated as APPROVED.
     * Stored as plain text (not @Enumerated) so Hibernate doesn't add a CHECK constraint.
     */
    @Column(length = 20)
    private String approvalStatus = APPROVED;

    private Integer experienceYears;

    @Column(length = 1000)
    private String applicationNote;

    private LocalDateTime approvedAt;

    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";

    private Double lastLatitude;
    private Double lastLongitude;
    private LocalDateTime lastLocationAt;
    private LocalDateTime lastSeenAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public String getBaseZipCode() { return baseZipCode; }
    public void setBaseZipCode(String baseZipCode) { this.baseZipCode = baseZipCode; }

    public String getServiceZipCodes() { return serviceZipCodes; }
    public void setServiceZipCodes(String serviceZipCodes) { this.serviceZipCodes = serviceZipCodes; }

    public Integer getServiceRadiusMiles() { return serviceRadiusMiles; }
    public void setServiceRadiusMiles(Integer serviceRadiusMiles) { this.serviceRadiusMiles = serviceRadiusMiles; }

    public BigDecimal getCommissionPercent() { return commissionPercent; }
    public void setCommissionPercent(BigDecimal commissionPercent) { this.commissionPercent = commissionPercent; }

    public String getSkills() { return skills; }
    public void setSkills(String skills) { this.skills = skills; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public Double getLastLatitude() { return lastLatitude; }
    public void setLastLatitude(Double lastLatitude) { this.lastLatitude = lastLatitude; }

    public Double getLastLongitude() { return lastLongitude; }
    public void setLastLongitude(Double lastLongitude) { this.lastLongitude = lastLongitude; }

    public LocalDateTime getLastLocationAt() { return lastLocationAt; }
    public void setLastLocationAt(LocalDateTime lastLocationAt) { this.lastLocationAt = lastLocationAt; }

    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public String getApprovalStatus() { return approvalStatus == null ? APPROVED : approvalStatus; }
    public void setApprovalStatus(String approvalStatus) { this.approvalStatus = approvalStatus; }

    public boolean isPending() { return PENDING.equals(getApprovalStatus()); }
    public boolean isRejected() { return REJECTED.equals(getApprovalStatus()); }

    public Integer getExperienceYears() { return experienceYears; }
    public void setExperienceYears(Integer experienceYears) { this.experienceYears = experienceYears; }

    public String getApplicationNote() { return applicationNote; }
    public void setApplicationNote(String applicationNote) { this.applicationNote = applicationNote; }

    public LocalDateTime getApprovedAt() { return approvedAt; }
    public void setApprovedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; }
}

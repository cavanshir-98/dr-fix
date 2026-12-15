package tech.masterfix.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.masterfix.dto.ApproveTechnicianRequest;
import tech.masterfix.dto.LocationRequest;
import tech.masterfix.dto.TechnicianApplicationRequest;
import tech.masterfix.dto.TechnicianRequest;
import tech.masterfix.dto.TechnicianResponse;
import tech.masterfix.model.Booking;
import tech.masterfix.model.BookingStatus;
import tech.masterfix.model.JobEventType;
import tech.masterfix.model.Technician;
import tech.masterfix.repository.BookingRepository;
import tech.masterfix.repository.JobEventRepository;
import tech.masterfix.repository.TechnicianRepository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class TechnicianService {

    private static final Logger log = LoggerFactory.getLogger(TechnicianService.class);

    private final TechnicianRepository technicianRepository;
    private final BookingRepository bookingRepository;
    private final JobEventRepository jobEventRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailNotificationService emailNotificationService;

    public TechnicianService(TechnicianRepository technicianRepository,
                             BookingRepository bookingRepository,
                             JobEventRepository jobEventRepository,
                             PasswordEncoder passwordEncoder,
                             EmailNotificationService emailNotificationService) {
        this.technicianRepository = technicianRepository;
        this.bookingRepository = bookingRepository;
        this.jobEventRepository = jobEventRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailNotificationService = emailNotificationService;
    }

    public Technician getById(Long id) {
        return technicianRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Technician not found"));
    }

    public Technician getByEmail(String email) {
        return technicianRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new IllegalArgumentException("Technician not found"));
    }

    @Transactional
    public TechnicianResponse create(TechnicianRequest request) {
        String email = request.email().trim().toLowerCase();
        if (technicianRepository.existsByEmailIgnoreCase(email)) {
            throw new IllegalArgumentException("A technician with this email already exists");
        }
        if (request.password() == null || request.password().length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters");
        }
        Technician t = new Technician();
        apply(t, request);
        t.setEmail(email);
        t.setPasswordHash(passwordEncoder.encode(request.password()));
        return toResponse(technicianRepository.save(t));
    }

    @Transactional
    public TechnicianResponse update(Long id, TechnicianRequest request) {
        Technician t = getById(id);
        String email = request.email().trim().toLowerCase();
        if (!t.getEmail().equalsIgnoreCase(email) && technicianRepository.existsByEmailIgnoreCase(email)) {
            throw new IllegalArgumentException("A technician with this email already exists");
        }
        apply(t, request);
        t.setEmail(email);
        if (request.password() != null && !request.password().isBlank()) {
            if (request.password().length() < 6) {
                throw new IllegalArgumentException("Password must be at least 6 characters");
            }
            t.setPasswordHash(passwordEncoder.encode(request.password()));
        }
        return toResponse(t);
    }

    @Transactional
    public TechnicianResponse setActive(Long id, boolean active) {
        Technician t = getById(id);
        if (active && !Technician.APPROVED.equals(t.getApprovalStatus())) {
            throw new IllegalArgumentException("Approve the application first");
        }
        t.setActive(active);
        return toResponse(t);
    }

    // ---------- Applications ("Join as a technician") ----------

    /** Public application: stored as PENDING + inactive until the manager approves it. */
    @Transactional
    public void apply(TechnicianApplicationRequest r) {
        if (r.website() != null && !r.website().isBlank()) {
            log.info("Technician application ignored (honeypot filled)");
            return; // pretend success for bots
        }
        String email = r.email().trim().toLowerCase();
        if (technicianRepository.existsByEmailIgnoreCase(email)) {
            throw new IllegalArgumentException("An application or account with this email already exists");
        }
        Technician t = new Technician();
        t.setFullName(r.fullName().trim());
        t.setEmail(email);
        t.setPhone(r.phone().trim());
        t.setPasswordHash(passwordEncoder.encode(r.password()));
        t.setBaseZipCode(ZipGeoService.normalizeZip(r.baseZipCode()));
        t.setServiceRadiusMiles(r.serviceRadiusMiles() != null ? r.serviceRadiusMiles() : 25);
        t.setSkills(r.skills() == null || r.skills().isBlank() ? null : r.skills().trim());
        t.setExperienceYears(r.experienceYears());
        t.setApplicationNote(r.note() == null || r.note().isBlank() ? null : r.note().trim());
        t.setApprovalStatus(Technician.PENDING);
        t.setActive(false);
        technicianRepository.save(t);

        try {
            emailNotificationService.sendToOwner(
                    "New technician application — " + t.getFullName(),
                    "A new technician applied to join DrFix.\n\n"
                            + "Name: " + t.getFullName() + "\n"
                            + "Phone: " + t.getPhone() + "\n"
                            + "Email: " + t.getEmail() + "\n"
                            + "ZIP: " + t.getBaseZipCode() + " (+" + t.getServiceRadiusMiles() + " mi)\n"
                            + "Experience: " + (t.getExperienceYears() != null ? t.getExperienceYears() + " years" : "-") + "\n"
                            + "Skills: " + (t.getSkills() != null ? t.getSkills() : "-") + "\n"
                            + "Message: " + (t.getApplicationNote() != null ? t.getApplicationNote() : "-") + "\n\n"
                            + "Review it in the Manager CRM → Technicians → Applications.",
                    "technician-application");
        } catch (Exception e) {
            log.warn("Could not email technician application: {}", e.getMessage());
        }
    }

    @Transactional
    public TechnicianResponse approve(Long id, ApproveTechnicianRequest r) {
        Technician t = getById(id);
        if (Technician.APPROVED.equals(t.getApprovalStatus())) {
            throw new IllegalArgumentException("Technician is already approved");
        }
        if (r != null && r.commissionPercent() != null) t.setCommissionPercent(r.commissionPercent());
        if (r != null && r.serviceRadiusMiles() != null) t.setServiceRadiusMiles(r.serviceRadiusMiles());
        t.setApprovalStatus(Technician.APPROVED);
        t.setApprovedAt(LocalDateTime.now());
        t.setActive(true);
        return toResponse(t);
    }

    @Transactional
    public TechnicianResponse reject(Long id) {
        Technician t = getById(id);
        if (!t.isPending()) {
            throw new IllegalArgumentException("Only pending applications can be rejected");
        }
        t.setApprovalStatus(Technician.REJECTED);
        t.setActive(false);
        return toResponse(t);
    }

    @Transactional
    public void updateLocation(Technician technician, LocationRequest location) {
        LocalDateTime now = LocalDateTime.now();
        technician.setLastLatitude(location.latitude());
        technician.setLastLongitude(location.longitude());
        technician.setLastLocationAt(now);
        technician.setLastSeenAt(now);
        technicianRepository.save(technician);
    }

    @Transactional
    public void touch(Technician technician) {
        technician.setLastSeenAt(LocalDateTime.now());
        technicianRepository.save(technician);
    }

    private void apply(Technician t, TechnicianRequest r) {
        t.setFullName(r.fullName().trim());
        t.setPhone(r.phone().trim());
        t.setBaseZipCode(ZipGeoService.normalizeZip(r.baseZipCode()));
        t.setServiceZipCodes(normalizeZipList(r.serviceZipCodes()));
        t.setServiceRadiusMiles(r.serviceRadiusMiles() != null ? r.serviceRadiusMiles() : 25);
        t.setCommissionPercent(r.commissionPercent() != null ? r.commissionPercent() : new BigDecimal("50"));
        t.setSkills(r.skills() == null || r.skills().isBlank() ? null : r.skills().trim());
        if (r.active() != null) t.setActive(r.active());
    }

    static String normalizeZipList(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String joined = Arrays.stream(raw.split("[,;\\s]+"))
                .map(ZipGeoService::normalizeZip)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.joining(","));
        return joined.isEmpty() ? null : joined;
    }

    static Set<String> zipSet(Technician t) {
        Set<String> zips = new HashSet<>();
        if (t.getBaseZipCode() != null) zips.add(t.getBaseZipCode());
        if (t.getServiceZipCodes() != null) zips.addAll(Arrays.asList(t.getServiceZipCodes().split(",")));
        return zips;
    }

    static boolean hasSkill(Technician t, String applianceType) {
        if (t.getSkills() == null || t.getSkills().isBlank() || applianceType == null) return true;
        String type = applianceType.toLowerCase();
        // Whole-word match: skill "Refrigerator" matches "Commercial Refrigerator",
        // but skill "Dishwasher" must NOT match a "Washer" job.
        return Arrays.stream(t.getSkills().split(","))
                .map(s -> s.trim().toLowerCase())
                .filter(s -> !s.isEmpty())
                .anyMatch(s -> type.equals(s)
                        || java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(s) + "\\b").matcher(type).find());
    }

    // ---------- Responses with stats ----------

    @Transactional(readOnly = true)
    public List<TechnicianResponse> listWithStats() {
        List<Technician> technicians = technicianRepository.findAllByOrderByFullNameAsc();
        Map<Long, List<Booking>> jobsByTech = bookingRepository.findAllWithTechnician().stream()
                .filter(b -> b.getTechnician() != null)
                .collect(Collectors.groupingBy(b -> b.getTechnician().getId()));
        Map<JobEventType, Map<Long, Long>> counts = new EnumMap<>(JobEventType.class);
        for (JobEventType type : List.of(JobEventType.CLAIMED, JobEventType.ASSIGNED_BY_ADMIN,
                JobEventType.DECLINED, JobEventType.RELEASED)) {
            counts.put(type, eventCounts(type));
        }
        return technicians.stream()
                .map(t -> toResponse(t, jobsByTech.getOrDefault(t.getId(), List.of()), counts))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public TechnicianResponse toResponse(Technician t) {
        Map<JobEventType, Map<Long, Long>> counts = new EnumMap<>(JobEventType.class);
        for (JobEventType type : List.of(JobEventType.CLAIMED, JobEventType.ASSIGNED_BY_ADMIN,
                JobEventType.DECLINED, JobEventType.RELEASED)) {
            counts.put(type, eventCounts(type));
        }
        List<Booking> jobs = t.getId() == null ? List.of() : bookingRepository.findByTechnicianIdOrderByCreatedAtDesc(t.getId());
        return toResponse(t, jobs, counts);
    }

    private Map<Long, Long> eventCounts(JobEventType type) {
        Map<Long, Long> map = new HashMap<>();
        for (Object[] row : jobEventRepository.countByTechnicianAndType(type)) {
            map.put((Long) row[0], (Long) row[1]);
        }
        return map;
    }

    private TechnicianResponse toResponse(Technician t, List<Booking> jobs, Map<JobEventType, Map<Long, Long>> counts) {
        YearMonth thisMonth = YearMonth.now();
        long active = 0, awaiting = 0, completed = 0;
        BigDecimal revenue = BigDecimal.ZERO, earned = BigDecimal.ZERO;
        BigDecimal earnedMonth = BigDecimal.ZERO, revenueMonth = BigDecimal.ZERO;

        for (Booking b : jobs) {
            if (b.getStatus().isActive()) {
                active++;
                if (b.getAcceptedAt() == null) awaiting++;
            }
            if (b.getStatus() == BookingStatus.COMPLETED) {
                completed++;
                BigDecimal amount = nz(b.getJobAmount());
                BigDecimal earning = nz(b.getTechnicianEarning());
                revenue = revenue.add(amount);
                earned = earned.add(earning);
                if (b.getCompletedAt() != null && YearMonth.from(b.getCompletedAt()).equals(thisMonth)) {
                    revenueMonth = revenueMonth.add(amount);
                    earnedMonth = earnedMonth.add(earning);
                }
            }
        }

        Long id = t.getId();
        TechnicianResponse.Stats stats = new TechnicianResponse.Stats(
                active, awaiting, completed,
                counts.get(JobEventType.CLAIMED).getOrDefault(id, 0L),
                counts.get(JobEventType.ASSIGNED_BY_ADMIN).getOrDefault(id, 0L),
                counts.get(JobEventType.DECLINED).getOrDefault(id, 0L),
                counts.get(JobEventType.RELEASED).getOrDefault(id, 0L),
                revenue, earned, earnedMonth, revenueMonth);

        return new TechnicianResponse(
                t.getId(), t.getFullName(), t.getEmail(), t.getPhone(),
                t.getBaseZipCode(), t.getServiceZipCodes(), t.getServiceRadiusMiles(),
                t.getCommissionPercent(), t.getSkills(), t.isActive(),
                t.getApprovalStatus(), t.getExperienceYears(), t.getApplicationNote(),
                t.getLastLatitude(), t.getLastLongitude(), t.getLastLocationAt(), t.getLastSeenAt(),
                t.getCreatedAt(), stats);
    }

    static BigDecimal nz(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}

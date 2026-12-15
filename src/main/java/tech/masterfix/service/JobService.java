package tech.masterfix.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.masterfix.dto.*;
import tech.masterfix.model.*;
import tech.masterfix.repository.BookingRepository;
import tech.masterfix.repository.JobEventRepository;
import tech.masterfix.repository.TechnicianRepository;
import tech.masterfix.service.ZipGeoService.GeoPoint;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/**
 * CRM job workflow.
 *
 * <pre>
 * CONFIRMED (open pool) --claim--> ASSIGNED (accepted) --start--> IN_PROGRESS --complete--> COMPLETED
 *        ^   admin assign -> ASSIGNED (awaiting acceptance) --accept--> ASSIGNED (accepted)
 *        |__________ decline / release / admin unassign ______________|
 * </pre>
 */
@Service
public class JobService {

    /** Live GPS older than this falls back to the technician's base ZIP. */
    private static final long LIVE_LOCATION_MAX_AGE_MINUTES = 120;
    /** "Online" = technician app pinged within this window. */
    private static final long ONLINE_WINDOW_MINUTES = 15;
    private static final List<BookingStatus> OPEN_STATUSES = List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED);

    private final BookingRepository bookingRepository;
    private final JobEventRepository jobEventRepository;
    private final TechnicianRepository technicianRepository;
    private final TechnicianService technicianService;
    private final ZipGeoService zipGeoService;

    public JobService(BookingRepository bookingRepository,
                      JobEventRepository jobEventRepository,
                      TechnicianRepository technicianRepository,
                      TechnicianService technicianService,
                      ZipGeoService zipGeoService) {
        this.bookingRepository = bookingRepository;
        this.jobEventRepository = jobEventRepository;
        this.technicianRepository = technicianRepository;
        this.technicianService = technicianService;
        this.zipGeoService = zipGeoService;
    }

    // =====================================================================
    // Technician side
    // =====================================================================

    @Transactional
    public TechnicianDashboard technicianDashboard(String email) {
        Technician tech = technicianService.getByEmail(email);
        technicianService.touch(tech);

        List<GeoPoint> techPoint = areaPoints(tech);
        String source = liveLocation(tech).isPresent() ? "live" : (!techPoint.isEmpty() ? "base-zip" : "none");

        List<JobResponse> mine = bookingRepository.findByTechnicianIdOrderByCreatedAtDesc(tech.getId()).stream()
                .map(b -> toJob(b, distance(techPoint, b), false))
                .collect(Collectors.toList());

        return new TechnicianDashboard(technicianService.toResponse(tech), mine,
                availableJobsFor(tech, techPoint), source);
    }

    private List<JobResponse> availableJobsFor(Technician tech, List<GeoPoint> techPoint) {
        if (!tech.isActive()) return List.of();
        Set<Long> refused = new HashSet<>(jobEventRepository.findBookingIdsByTechnicianAndTypes(
                tech.getId(), List.of(JobEventType.DECLINED, JobEventType.RELEASED)));

        record Candidate(Booking booking, Double distance) {}
        return bookingRepository.findOpenJobs(OPEN_STATUSES).stream()
                .filter(b -> !refused.contains(b.getId()))
                .map(b -> new Candidate(b, distance(techPoint, b)))
                .filter(c -> isInArea(tech, c.booking(), c.distance()))
                .filter(c -> TechnicianService.hasSkill(tech, c.booking().getApplianceType()))
                .sorted(Comparator.comparing((Candidate c) -> c.distance() == null ? Double.MAX_VALUE : c.distance()))
                .map(c -> toJob(c.booking(), c.distance(), true))
                .collect(Collectors.toList());
    }

    @Transactional
    public JobResponse claim(String email, Long jobId) {
        Technician tech = activeTechnician(email);
        Booking job = getJob(jobId);
        if (!job.getStatus().isOpen() || job.getTechnician() != null) {
            throw new IllegalArgumentException("This job has already been taken");
        }
        Double distance = distance(areaPoints(tech), job);
        if (!isInArea(tech, job, distance)) {
            throw new IllegalArgumentException("This job is outside your service area");
        }
        int updated = bookingRepository.claim(jobId, tech, LocalDateTime.now());
        if (updated == 0) {
            throw new IllegalArgumentException("Sorry, another technician just took this job");
        }
        Booking claimed = getJob(jobId);
        log(claimed, tech, JobEventType.CLAIMED, distance != null ? String.format("%.1f mi away", distance) : null, email);
        return toJob(claimed, distance, false);
    }

    @Transactional
    public JobResponse accept(String email, Long jobId) {
        Technician tech = activeTechnician(email);
        Booking job = ownedJob(tech, jobId);
        if (job.getStatus() != BookingStatus.ASSIGNED || job.getAcceptedAt() != null) {
            throw new IllegalArgumentException("Job is not waiting for acceptance");
        }
        job.setAcceptedAt(LocalDateTime.now());
        log(job, tech, JobEventType.ACCEPTED, null, email);
        return toJob(job, null, false);
    }

    /** Decline an offered job, or give back an accepted job that has not been started yet. */
    @Transactional
    public JobResponse decline(String email, Long jobId, String reason) {
        Technician tech = technicianService.getByEmail(email);
        Booking job = ownedJob(tech, jobId);
        if (job.getStatus() != BookingStatus.ASSIGNED) {
            throw new IllegalArgumentException("Only jobs that have not started can be declined");
        }
        JobEventType type = job.getAcceptedAt() == null ? JobEventType.DECLINED : JobEventType.RELEASED;
        returnToPool(job);
        log(job, tech, type, reason, email);
        return toJob(job, null, false);
    }

    @Transactional
    public JobResponse start(String email, Long jobId) {
        Technician tech = activeTechnician(email);
        Booking job = ownedJob(tech, jobId);
        if (job.getStatus() != BookingStatus.ASSIGNED) {
            throw new IllegalArgumentException("Job cannot be started");
        }
        LocalDateTime now = LocalDateTime.now();
        if (job.getAcceptedAt() == null) {
            job.setAcceptedAt(now);
            log(job, tech, JobEventType.ACCEPTED, null, email);
        }
        job.setStatus(BookingStatus.IN_PROGRESS);
        job.setStartedAt(now);
        log(job, tech, JobEventType.STARTED, null, email);
        return toJob(job, null, false);
    }

    @Transactional
    public JobResponse completeByTechnician(String email, Long jobId, CompleteJobRequest request) {
        Technician tech = technicianService.getByEmail(email);
        Booking job = ownedJob(tech, jobId);
        complete(job, request, email);
        return toJob(job, null, false);
    }

    // =====================================================================
    // Admin side
    // =====================================================================

    @Transactional(readOnly = true)
    public DashboardResponse dashboard() {
        List<Booking> all = bookingRepository.findAllWithTechnician();
        LocalDate today = LocalDate.now();
        YearMonth month = YearMonth.now();

        long open = 0, awaiting = 0, active = 0, doneToday = 0, doneMonth = 0, cancelledMonth = 0;
        BigDecimal revMonth = BigDecimal.ZERO, payMonth = BigDecimal.ZERO, partsMonth = BigDecimal.ZERO;
        BigDecimal revAll = BigDecimal.ZERO, payAll = BigDecimal.ZERO;

        for (Booking b : all) {
            BookingStatus s = b.getStatus();
            if (s.isOpen() && b.getTechnician() == null) open++;
            if (s.isActive()) {
                active++;
                if (b.getAcceptedAt() == null) awaiting++;
            }
            if (s == BookingStatus.CANCELLED && YearMonth.from(b.getCreatedAt()).equals(month)) cancelledMonth++;
            if (s == BookingStatus.COMPLETED) {
                BigDecimal amount = TechnicianService.nz(b.getJobAmount());
                BigDecimal pay = TechnicianService.nz(b.getTechnicianEarning());
                revAll = revAll.add(amount);
                payAll = payAll.add(pay);
                LocalDateTime done = b.getCompletedAt();
                if (done != null && done.toLocalDate().equals(today)) doneToday++;
                if (done != null && YearMonth.from(done).equals(month)) {
                    doneMonth++;
                    revMonth = revMonth.add(amount);
                    payMonth = payMonth.add(pay);
                    partsMonth = partsMonth.add(TechnicianService.nz(b.getPartsCost()));
                }
            }
        }

        List<Technician> techs = technicianRepository.findByActiveTrue();
        LocalDateTime onlineSince = LocalDateTime.now().minusMinutes(ONLINE_WINDOW_MINUTES);
        long online = techs.stream().filter(t -> t.getLastSeenAt() != null && t.getLastSeenAt().isAfter(onlineSince)).count();

        return new DashboardResponse(open, awaiting, active, doneToday, doneMonth, cancelledMonth,
                revMonth, payMonth, partsMonth, revMonth.subtract(payMonth).subtract(partsMonth),
                revAll, payAll, techs.size(), online);
    }

    @Transactional(readOnly = true)
    public List<JobResponse> listJobs(String filter) {
        return bookingRepository.findAllWithTechnician().stream()
                .filter(b -> matchesFilter(b, filter))
                .map(b -> toJob(b, null, false))
                .collect(Collectors.toList());
    }

    private static boolean matchesFilter(Booking b, String filter) {
        if (filter == null || filter.isBlank() || filter.equalsIgnoreCase("all")) return true;
        return switch (filter.toLowerCase()) {
            case "open" -> b.getStatus().isOpen() && b.getTechnician() == null;
            case "awaiting" -> b.getStatus() == BookingStatus.ASSIGNED && b.getAcceptedAt() == null;
            case "active" -> b.getStatus().isActive();
            case "completed" -> b.getStatus() == BookingStatus.COMPLETED;
            case "cancelled" -> b.getStatus() == BookingStatus.CANCELLED;
            default -> true;
        };
    }

    @Transactional(readOnly = true)
    public List<JobEventResponse> jobHistory(Long jobId) {
        return jobEventRepository.findByBookingId(jobId).stream().map(this::toEvent).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<JobEventResponse> recentEvents(int limit) {
        return jobEventRepository.findRecent(PageRequest.of(0, Math.min(Math.max(limit, 1), 500))).stream()
                .map(this::toEvent).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<TechnicianSuggestion> suggestTechnicians(Long jobId) {
        Booking job = getJob(jobId);
        Map<Long, Long> activeCounts = bookingRepository.findAllWithTechnician().stream()
                .filter(b -> b.getTechnician() != null && b.getStatus().isActive())
                .collect(Collectors.groupingBy(b -> b.getTechnician().getId(), Collectors.counting()));

        return technicianRepository.findByActiveTrue().stream()
                .map(t -> {
                    Double d = distance(areaPoints(t), job);
                    String zip = ZipGeoService.normalizeZip(job.getZipCode());
                    boolean covers = zip != null && TechnicianService.zipSet(t).contains(zip);
                    boolean within = d != null && d <= t.getServiceRadiusMiles();
                    return new TechnicianSuggestion(t.getId(), t.getFullName(), t.getPhone(),
                            d == null ? null : round1(d), covers, within,
                            TechnicianService.hasSkill(t, job.getApplianceType()),
                            activeCounts.getOrDefault(t.getId(), 0L));
                })
                .sorted(Comparator
                        .comparing((TechnicianSuggestion s) -> !(s.coversZip() || s.withinRadius()))
                        .thenComparing(s -> s.distanceMiles() == null ? Double.MAX_VALUE : s.distanceMiles()))
                .collect(Collectors.toList());
    }

    @Transactional
    public JobResponse assign(Long jobId, Long technicianId, String admin) {
        Booking job = getJob(jobId);
        if (job.getStatus() == BookingStatus.COMPLETED || job.getStatus() == BookingStatus.CANCELLED) {
            throw new IllegalArgumentException("Closed jobs cannot be reassigned");
        }
        Technician tech = technicianService.getById(technicianId);
        if (!tech.isActive()) {
            throw new IllegalArgumentException("Technician is deactivated");
        }
        Technician previous = job.getTechnician();
        if (previous != null) {
            if (previous.getId().equals(tech.getId())) {
                throw new IllegalArgumentException("Job is already assigned to this technician");
            }
            log(job, previous, JobEventType.UNASSIGNED_BY_ADMIN, "Reassigned to " + tech.getFullName(), admin);
        }
        job.setTechnician(tech);
        job.setStatus(BookingStatus.ASSIGNED);
        job.setAssignedAt(LocalDateTime.now());
        job.setAcceptedAt(null);
        job.setStartedAt(null);
        log(job, tech, JobEventType.ASSIGNED_BY_ADMIN, null, admin);
        return toJob(job, null, false);
    }

    @Transactional
    public JobResponse unassign(Long jobId, String admin) {
        Booking job = getJob(jobId);
        if (job.getTechnician() == null || !job.getStatus().isActive()) {
            throw new IllegalArgumentException("Job has no active technician");
        }
        Technician previous = job.getTechnician();
        returnToPool(job);
        log(job, previous, JobEventType.UNASSIGNED_BY_ADMIN, null, admin);
        return toJob(job, null, false);
    }

    @Transactional
    public JobResponse cancel(Long jobId, String note, String admin) {
        Booking job = getJob(jobId);
        if (job.getStatus() == BookingStatus.COMPLETED || job.getStatus() == BookingStatus.CANCELLED) {
            throw new IllegalArgumentException("Job is already closed");
        }
        job.setStatus(BookingStatus.CANCELLED);
        log(job, job.getTechnician(), JobEventType.CANCELLED, note, admin);
        return toJob(job, null, false);
    }

    @Transactional
    public JobResponse completeByAdmin(Long jobId, CompleteJobRequest request, String admin) {
        Booking job = getJob(jobId);
        if (job.getTechnician() == null) {
            throw new IllegalArgumentException("Assign a technician before completing the job");
        }
        complete(job, request, admin);
        return toJob(job, null, false);
    }

    @Transactional
    public JobResponse updateFinancials(Long jobId, JobFinancialsRequest request) {
        Booking job = getJob(jobId);
        if (job.getStatus() != BookingStatus.COMPLETED) {
            throw new IllegalArgumentException("Money can only be edited on completed jobs");
        }
        if (request.jobAmount() != null) job.setJobAmount(money(request.jobAmount()));
        if (request.partsCost() != null) job.setPartsCost(money(request.partsCost()));
        job.setTechnicianEarning(request.technicianEarning() != null
                ? money(request.technicianEarning())
                : calculateEarning(job.getTechnician(), job.getJobAmount(), job.getPartsCost()));
        return toJob(job, null, false);
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    private void complete(Booking job, CompleteJobRequest request, String actor) {
        if (!job.getStatus().isActive()) {
            throw new IllegalArgumentException("Only assigned or in-progress jobs can be completed");
        }
        BigDecimal amount = money(request.jobAmount());
        BigDecimal parts = money(request.partsCost() != null ? request.partsCost() : BigDecimal.ZERO);
        if (parts.compareTo(amount) > 0) {
            throw new IllegalArgumentException("Parts cost cannot be greater than the job amount");
        }
        LocalDateTime now = LocalDateTime.now();
        if (job.getAcceptedAt() == null) job.setAcceptedAt(now);
        if (job.getStartedAt() == null) job.setStartedAt(now);
        job.setCompletedAt(now);
        job.setStatus(BookingStatus.COMPLETED);
        job.setJobAmount(amount);
        job.setPartsCost(parts);
        job.setTechnicianEarning(calculateEarning(job.getTechnician(), amount, parts));
        if (request.note() != null && !request.note().isBlank()) job.setTechnicianNote(request.note().trim());
        log(job, job.getTechnician(), JobEventType.COMPLETED, "$" + amount.toPlainString(), actor);
    }

    /** Technician gets commission% of (amount - parts). */
    static BigDecimal calculateEarning(Technician tech, BigDecimal amount, BigDecimal parts) {
        BigDecimal base = TechnicianService.nz(amount).subtract(TechnicianService.nz(parts)).max(BigDecimal.ZERO);
        BigDecimal pct = tech != null ? tech.getCommissionPercent() : BigDecimal.ZERO;
        return base.multiply(pct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private void returnToPool(Booking job) {
        job.setTechnician(null);
        job.setStatus(BookingStatus.CONFIRMED);
        job.setAssignedAt(null);
        job.setAcceptedAt(null);
        job.setStartedAt(null);
    }

    private boolean isInArea(Technician tech, Booking job, Double distance) {
        String zip = ZipGeoService.normalizeZip(job.getZipCode());
        if (zip != null && TechnicianService.zipSet(tech).contains(zip)) return true;
        return distance != null && distance <= tech.getServiceRadiusMiles();
    }

    private Optional<GeoPoint> liveLocation(Technician t) {
        if (t.getLastLatitude() == null || t.getLastLongitude() == null || t.getLastLocationAt() == null) {
            return Optional.empty();
        }
        if (t.getLastLocationAt().isBefore(LocalDateTime.now().minusMinutes(LIVE_LOCATION_MAX_AGE_MINUTES))) {
            return Optional.empty();
        }
        return Optional.of(new GeoPoint(t.getLastLatitude(), t.getLastLongitude()));
    }

    /**
     * Every point the technician works from: live GPS (if recent), the base ZIP and each extra ZIP.
     * A job is "near" when it is within the radius of ANY of them, so one technician can cover
     * e.g. Philadelphia (base 19114) and Gainesville FL (extra 32653) at the same time.
     */
    private List<GeoPoint> areaPoints(Technician t) {
        List<GeoPoint> points = new ArrayList<>();
        liveLocation(t).ifPresent(points::add);
        zipGeoService.locate(t.getBaseZipCode()).ifPresent(points::add);
        if (t.getServiceZipCodes() != null) {
            for (String zip : t.getServiceZipCodes().split(",")) {
                zipGeoService.locate(zip.trim()).ifPresent(points::add);
            }
        }
        return points;
    }

    /** Distance to the closest of the technician's points. */
    private Double distance(List<GeoPoint> from, Booking job) {
        if (from.isEmpty()) return null;
        return zipGeoService.locate(job.getZipCode())
                .map(p -> from.stream().mapToDouble(f -> ZipGeoService.distanceMiles(f, p)).min().orElse(Double.MAX_VALUE))
                .map(JobService::round1)
                .orElse(null);
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private Technician activeTechnician(String email) {
        Technician tech = technicianService.getByEmail(email);
        if (!tech.isActive()) {
            throw new IllegalArgumentException("Your account is deactivated. Contact the office.");
        }
        return tech;
    }

    private Booking getJob(Long id) {
        return bookingRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Job not found"));
    }

    private Booking ownedJob(Technician tech, Long jobId) {
        Booking job = getJob(jobId);
        if (job.getTechnician() == null || !job.getTechnician().getId().equals(tech.getId())) {
            throw new IllegalArgumentException("This job is not assigned to you");
        }
        return job;
    }

    private void log(Booking job, Technician tech, JobEventType type, String note, String actor) {
        jobEventRepository.save(new JobEvent(job, tech, type, note, actor));
    }

    private JobEventResponse toEvent(JobEvent e) {
        Booking b = e.getBooking();
        Technician t = e.getTechnician();
        return new JobEventResponse(e.getId(), b.getId(), code(b), t != null ? t.getId() : null,
                t != null ? t.getFullName() : null, e.getType(), e.getNote(), e.getActor(), e.getCreatedAt());
    }

    private static String code(Booking b) {
        return String.format("DF-%06d", b.getId());
    }

    /**
     * @param poolView true when shown to a technician who has not taken the job yet:
     *                 customer contact details and street address are hidden.
     */
    private JobResponse toJob(Booking b, Double distance, boolean poolView) {
        Technician t = b.getTechnician();
        BigDecimal company = null;
        if (b.getJobAmount() != null) {
            company = b.getJobAmount()
                    .subtract(TechnicianService.nz(b.getPartsCost()))
                    .subtract(TechnicianService.nz(b.getTechnicianEarning()));
        }
        return new JobResponse(
                b.getId(), code(b),
                poolView ? firstName(b.getFullName()) : b.getFullName(),
                poolView ? null : b.getPhone(),
                poolView ? null : b.getEmail(),
                poolView ? null : b.getAddress(),
                b.getCity(), b.getState(), b.getZipCode(),
                b.getApplianceType(), b.getDescription(),
                b.getPreferredDate(), b.getPreferredTime(),
                b.getStatus(), b.getCreatedAt(),
                t != null ? t.getId() : null,
                t != null ? t.getFullName() : null,
                t != null ? t.getPhone() : null,
                b.getAssignedAt(), b.getAcceptedAt(), b.getStartedAt(), b.getCompletedAt(),
                b.getStatus() == BookingStatus.ASSIGNED && b.getAcceptedAt() == null,
                b.getJobAmount(), b.getPartsCost(), b.getTechnicianEarning(), company,
                b.getTechnicianNote(), distance, b.getSource() != null ? b.getSource() : "website",
                b.getSourceDetail());
    }

    private static String firstName(String fullName) {
        if (fullName == null || fullName.isBlank()) return null;
        return fullName.trim().split("\\s+")[0];
    }
}

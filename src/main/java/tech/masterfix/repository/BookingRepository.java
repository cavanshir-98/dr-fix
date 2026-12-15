package tech.masterfix.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import tech.masterfix.model.Booking;
import tech.masterfix.model.BookingStatus;
import tech.masterfix.model.Technician;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByPreferredDate(LocalDate date);
    Optional<Booking> findByIdAndEmail(Long id, String email);
    List<Booking> findAllByOrderByCreatedAtDesc();
    List<Booking> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    @Query("select b from Booking b left join fetch b.technician order by b.createdAt desc")
    List<Booking> findAllWithTechnician();

    @Query("select b from Booking b where b.technician is null and b.status in :statuses order by b.createdAt asc")
    List<Booking> findOpenJobs(Collection<BookingStatus> statuses);

    List<Booking> findByTechnicianIdOrderByCreatedAtDesc(Long technicianId);

    Optional<Booking> findFirstBySourceAndExternalId(String source, String externalId);

    /**
     * Atomic claim: succeeds only if nobody has taken the job yet.
     * Returns 1 when the technician got the job, 0 when someone else was faster.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
               set b.technician = :technician,
                   b.status = tech.masterfix.model.BookingStatus.ASSIGNED,
                   b.assignedAt = :now,
                   b.acceptedAt = :now
             where b.id = :id
               and b.technician is null
               and b.status in (tech.masterfix.model.BookingStatus.PENDING, tech.masterfix.model.BookingStatus.CONFIRMED)
            """)
    int claim(Long id, Technician technician, LocalDateTime now);
}

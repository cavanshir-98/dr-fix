package tech.masterfix.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import tech.masterfix.model.JobEvent;
import tech.masterfix.model.JobEventType;

import java.util.Collection;
import java.util.List;

public interface JobEventRepository extends JpaRepository<JobEvent, Long> {

    @Query("select e from JobEvent e join fetch e.booking left join fetch e.technician order by e.createdAt desc")
    List<JobEvent> findRecent(Pageable pageable);

    @Query("select e from JobEvent e left join fetch e.technician where e.booking.id = :bookingId order by e.createdAt asc")
    List<JobEvent> findByBookingId(Long bookingId);

    @Query("select e.technician.id, count(e) from JobEvent e where e.type = :type and e.technician is not null group by e.technician.id")
    List<Object[]> countByTechnicianAndType(JobEventType type);

    @Query("select distinct e.booking.id from JobEvent e where e.technician.id = :technicianId and e.type in :types")
    List<Long> findBookingIdsByTechnicianAndTypes(Long technicianId, Collection<JobEventType> types);
}

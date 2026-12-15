package tech.masterfix.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tech.masterfix.model.Technician;

import java.util.List;
import java.util.Optional;

public interface TechnicianRepository extends JpaRepository<Technician, Long> {
    Optional<Technician> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    List<Technician> findAllByOrderByFullNameAsc();
    List<Technician> findByActiveTrue();
}

package tech.masterfix.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tech.masterfix.model.ZipLocation;

public interface ZipLocationRepository extends JpaRepository<ZipLocation, String> {
}

package com.example.gabackend.repository;

import com.example.gabackend.model.FireProject;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FireProjectRepository extends JpaRepository<FireProject, Long> {
 // Audit runs before the controller transaction and must not acquire a write lock.
 @org.springframework.transaction.annotation.Transactional(readOnly = true)
 @org.springframework.data.jpa.repository.Query("select e from FireProject e where e.id = :id")
 java.util.Optional<FireProject> findSnapshotById(@org.springframework.data.repository.query.Param("id") Long id);
 @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
 java.util.Optional<FireProject> findById(Long id);

}

package com.example.gabackend.repository;
import com.example.gabackend.model.Receivable;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ReceivableRepository extends JpaRepository<Receivable,Long> {
 // Audit runs before the controller transaction and must not acquire a write lock.
 @org.springframework.transaction.annotation.Transactional(readOnly = true)
 @org.springframework.data.jpa.repository.Query("select e from Receivable e where e.id = :id")
 java.util.Optional<Receivable> findSnapshotById(@org.springframework.data.repository.query.Param("id") Long id);
 @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
 java.util.Optional<Receivable> findById(Long id);
 boolean existsBySourceKey(String sourceKey); }

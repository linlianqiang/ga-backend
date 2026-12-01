package com.example.gabackend.model;
import jakarta.persistence.*;
import java.time.Instant;
@Entity
@Table(name="audit_log")
public class AuditLog {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 public String actor;
 public Instant time=Instant.now();
 public String module;
 public String action;
 @Column(length=1000) public String record;
 @Column(columnDefinition="TEXT") public String changes;
}

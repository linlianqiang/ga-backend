package com.example.gabackend.model;

import jakarta.persistence.*;

@Entity
@Table(name="project_creation_request")
public class ProjectCreation {
    @Id @Column(length=36) public String id;
    @Column(nullable=false,length=64) public String fingerprint;
    @Lob @Column(columnDefinition="LONGTEXT") public String response;
}

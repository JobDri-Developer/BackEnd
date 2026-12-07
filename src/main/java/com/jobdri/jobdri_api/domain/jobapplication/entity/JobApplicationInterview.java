package com.jobdri.jobdri_api.domain.jobapplication.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "job_application_interviews")
public class JobApplicationInterview {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_application_id", nullable = false)
    private JobApplication jobApplication;

    @Column(nullable = false)
    private LocalDate interviewOn;

    private LocalTime interviewTime;

    @Column(length = 100)
    private String roundLabel;

    public static JobApplicationInterview create(JobApplication application) {
        JobApplicationInterview interview = new JobApplicationInterview();
        interview.jobApplication = application;
        return interview;
    }

    public void update(LocalDate interviewOn, LocalTime interviewTime, String roundLabel) {
        this.interviewOn = interviewOn;
        this.interviewTime = interviewTime;
        this.roundLabel = roundLabel == null || roundLabel.isBlank() ? null : roundLabel.trim();
    }
}

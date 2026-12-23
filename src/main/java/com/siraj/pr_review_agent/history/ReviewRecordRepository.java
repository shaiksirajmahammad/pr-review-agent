package com.siraj.pr_review_agent.history;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data generates the SQL for these queries from the method names. */
public interface ReviewRecordRepository extends JpaRepository<ReviewRecord, Long> {

    List<ReviewRecord> findAllByOrderByCreatedAtDescIdDesc(Pageable page);

    List<ReviewRecord> findByOwnerIgnoreCaseAndRepoIgnoreCaseOrderByCreatedAtDescIdDesc(
            String owner, String repo, Pageable page);

    /** Automatic reviews an account used since a moment (for the daily limit). */
    long countByTriggerAndOwnerIgnoreCaseAndStatusNotAndCreatedAtGreaterThanEqual(
            ReviewRecord.Trigger trigger, String owner, String excludedStatus, Instant since);

    boolean existsByOwnerIgnoreCaseAndStatusAndCreatedAtGreaterThanEqual(
            String owner, String status, Instant since);
}

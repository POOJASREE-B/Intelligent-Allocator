package com.intelligentallocator.repository;

import com.intelligentallocator.domain.TaskComment;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TaskCommentRepository extends JpaRepository<TaskComment, Long> {
    List<TaskComment> findByTaskIdOrderByCreatedAtAscIdAsc(Long taskId);

    @Query("select c.taskId, count(c) from TaskComment c where c.allocationId = :allocationId group by c.taskId")
    List<Object[]> countsByTask(@Param("allocationId") Long allocationId);
}

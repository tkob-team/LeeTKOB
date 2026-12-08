package com.leetkob.backend.submission;

/** Shared FAQ-02 rule for the one submission counted for each student and lab. */
public final class CountedSubmissionSql {

  /**
   * A query may append another CTE with a leading comma or append its final select directly. The
   * result includes only current class members and chooses the latest on-time submission regardless
   * of its judge verdict. Submission ID breaks equal receipt timestamps deterministically.
   */
  private static final String CTE_PREFIX =
      """
      with counted_submissions as (
        select distinct on (s.lab_id, s.student_id)
          s.id, s.lab_id, s.student_id, s.submitted_at
        from submissions s
        join labs l on l.id = s.lab_id
        join class_members m on m.class_id = l.class_id and m.user_id = s.student_id
        where\s\
      """;

  private static final String CTE_SUFFIX =
      """
       and s.submitted_at < l.due_at
        order by s.lab_id, s.student_id, s.submitted_at desc, s.id desc
      )
      """;

  /** Prefix another statement or CTE with counted submissions scoped to {@code :lab}. */
  public static String withCountedSubmissionsForLab(String sql) {
    return withScope("s.lab_id = :lab", sql);
  }

  /** Prefix another statement or CTE with counted submissions scoped to {@code :student}. */
  public static String withCountedSubmissionsForStudent(String sql) {
    return withScope("s.student_id = :student", sql);
  }

  private static String withScope(String scopePredicate, String sql) {
    return CTE_PREFIX + scopePredicate + CTE_SUFFIX + sql;
  }

  private CountedSubmissionSql() {}
}

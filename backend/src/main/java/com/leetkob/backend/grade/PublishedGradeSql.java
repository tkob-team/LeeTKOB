package com.leetkob.backend.grade;

/** One expression for both student grade paths and the TA correction list. */
public final class PublishedGradeSql {

  private static final String SCORE =
      """
      case when %1$s is null then null else coalesce(
        (select ga.score from grade_adjustments ga
         where ga.submission_id = %1$s order by ga.id desc limit 1),
        case when (select j.result ->> 'verdict' from judge_jobs j
                   where j.submission_id = %1$s) is distinct from 'AC' then 0::numeric
        else greatest(0::numeric, 10::numeric - coalesce((
          select sum(lc.deduction) from lab_constraints lc
          join findings f on f.submission_id = %1$s and f.constraint_code = lc.code
          left join lateral (
            select r.final_verdict from finding_reviews r
            where r.submission_id = f.submission_id and r.constraint_code = f.constraint_code
            order by r.reviewed_at desc, r.id desc limit 1
          ) lr on true
          where lc.lab_id = %2$s and coalesce(lr.final_verdict, f.verdict) = 'violation'
            and not exists (
              select 1 from deduction_appeals a
              join appeal_resolutions ar on ar.appeal_id = a.id
              where a.submission_id = f.submission_id
                and a.constraint_code = f.constraint_code and ar.decision = 'accept')
        ), 0::numeric)) end) end
      """;

  private PublishedGradeSql() {}

  /** SQL column references are fixed by callers, never taken from a request. */
  public static String score(String submission, String lab) {
    return SCORE.formatted(submission, lab);
  }
}

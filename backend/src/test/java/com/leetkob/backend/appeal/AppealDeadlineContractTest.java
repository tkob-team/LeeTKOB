package com.leetkob.backend.appeal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/** A request that crosses the seven-day deadline cannot create an out-of-window event. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AppealDeadlineContractTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @MockitoSpyBean private AppealRepository repository;

  @Test
  void deadlineIsCheckedAgainAtomicallyWithTheStoredCreationTime() throws Exception {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    UUID student = UUID.randomUUID();
    UUID classroom = UUID.randomUUID();
    UUID lab = UUID.randomUUID();
    UUID submission = UUID.randomUUID();
    jdbc.sql("insert into users (id) values (?)").param(student).update();
    jdbc.sql("insert into classes (id, name) values (?, 'Deadline')").param(classroom).update();
    jdbc.sql("insert into class_members values (?, ?)").params(classroom, student).update();
    jdbc.sql(
            """
            insert into labs (id, class_id, opens_at, due_at)
            values (?, ?, now() - interval '9 days', now() - interval '8 days')
            """)
        .params(lab, classroom)
        .update();
    jdbc.sql("insert into lab_constraints values (?, 'C1', 1, 'No sort', 3)").param(lab).update();
    jdbc.sql(
            """
            insert into submissions
              (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
            values (?, ?, ?, ?, 'sort(a);', 8, now() - interval '8 days 1 hour')
            """)
        .params(submission, lab, student, submission.toString())
        .update();
    jdbc.sql(
            """
            insert into judge_jobs (submission_id, enqueued_at, finished_at, result)
            values (?, now(), now(), '{"verdict":"AC","tests":[{"number":1,"verdict":"AC"}]}')
            """)
        .param(submission)
        .update();
    jdbc.sql(
            """
            insert into findings (submission_id, constraint_code, verdict, source)
            values (?, 'C1', 'violation', 'hard_rule')
            """)
        .param(submission)
        .update();

    doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              jdbc.sql(
                      """
                      select pg_sleep(greatest(0, extract(epoch from
                        published_at + interval '7 days' - clock_timestamp())) + 0.05)
                      from labs where id = ?
                      """)
                  .param(lab)
                  .query((row, number) -> true)
                  .single();
              return result;
            })
        .when(repository)
        .hasDeduction(lab, submission, "C1");
    jdbc.sql(
            """
            update labs set published_at = clock_timestamp() - interval '7 days' + interval '2 seconds',
              published_by = ? where id = ?
            """)
        .params(student, lab)
        .update();

    mvc.perform(
            post("/labs/" + lab + "/submissions/" + submission + "/appeals/C1")
                .with(
                    jwt().jwt(token -> token.subject(student.toString()).claim("role", "STUDENT")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Review at the cutoff\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:appeal-window-closed"));
    verify(repository).hasDeduction(lab, submission, "C1");
    assertEquals(
        0, jdbc.sql("select count(*) from deduction_appeals").query(Integer.class).single());
  }
}

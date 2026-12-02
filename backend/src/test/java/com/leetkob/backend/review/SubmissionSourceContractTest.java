package com.leetkob.backend.review;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * {@code GET /labs/{labId}/submissions/{submissionId}/source}, as specified in
 * docs/contract/get-submission-source.md.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SubmissionSourceContractTest {

  private static final String PATH = "/labs/{lab}/submissions/{submission}/source";
  private static final String CODE = "#include <cstdio>\n// xin chào\nint main() { return 0; }\n";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID ta;
  private UUID otherTa;
  private UUID admin;
  private UUID alice;
  private UUID lab;
  private UUID otherLab;

  @BeforeEach
  void seed() {
    jdbc.sql(
            "truncate model_calls, submissions, labs, class_members, class_tas, classes, users"
                + " cascade")
        .update();
    ta = user("TA");
    otherTa = user("TA");
    admin = user("ADMIN");
    alice = user("STUDENT");
    final UUID classId = UUID.randomUUID();
    final UUID otherClass = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Home'), (?, 'Other')")
        .params(classId, otherClass)
        .update();
    jdbc.sql("insert into class_tas values (?, ?), (?, ?)")
        .params(classId, ta, otherClass, otherTa)
        .update();
    jdbc.sql("insert into class_members values (?, ?)").params(classId, alice).update();
    lab = lab(classId);
    otherLab = lab(classId);
  }

  @Test
  void taOfTheLabSeesTheWholeSource() throws Exception {
    UUID counted = submission(lab, CODE, 5400);
    UUID late = submission(lab, "int late;\n", -600); // after the deadline: never counted
    UUID earlier = submission(lab, "int earlier;\n", 7200);

    mvc.perform(get(PATH, lab, counted).with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.language").value("cpp"))
        .andExpect(jsonPath("$.source").value(CODE))
        .andExpect(jsonPath("$.lineCount").value(3));
    mvc.perform(get(PATH, lab, late).with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.source").value("int late;\n"));
    mvc.perform(get(PATH, lab, earlier).with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.source").value("int earlier;\n"));
  }

  @Test
  void lineCountFollowsTheLineBreaks() throws Exception {
    mvc.perform(get(PATH, lab, submission(lab, "a\nb", 100)).with(actor(ta, "TA")))
        .andExpect(jsonPath("$.lineCount").value(2));
    mvc.perform(get(PATH, lab, submission(lab, "a\nb\n", 100)).with(actor(ta, "TA")))
        .andExpect(jsonPath("$.lineCount").value(2));
    mvc.perform(get(PATH, lab, submission(lab, "one line", 100)).with(actor(ta, "TA")))
        .andExpect(jsonPath("$.lineCount").value(1));
    mvc.perform(get(PATH, lab, submission(lab, "\n\n", 100)).with(actor(ta, "TA")))
        .andExpect(jsonPath("$.lineCount").value(2));
  }

  @Test
  void studentAndAdminAreForbidden() throws Exception {
    UUID own = submission(lab, CODE, 100);
    mvc.perform(get(PATH, lab, own).with(actor(alice, "STUDENT")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:forbidden-role"));
    mvc.perform(get(PATH, lab, own).with(actor(admin, "ADMIN")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:forbidden-role"));
  }

  @Test
  void taOfAnotherClassGetsLabNotFound() throws Exception {
    UUID id = submission(lab, CODE, 100);
    mvc.perform(get(PATH, lab, id).with(actor(otherTa, "TA")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-found"));
    mvc.perform(get(PATH, UUID.randomUUID(), id).with(actor(ta, "TA")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-found"));
  }

  @Test
  void submissionOfAnotherLabOrUnknownGetsSubmissionNotFound() throws Exception {
    UUID inOtherLab = submission(otherLab, CODE, 100);
    mvc.perform(get(PATH, lab, inOtherLab).with(actor(ta, "TA")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:submission-not-found"));
    mvc.perform(get(PATH, lab, UUID.randomUUID()).with(actor(ta, "TA")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:submission-not-found"));
  }

  @Test
  void malformedIdsAreInvalidRequests() throws Exception {
    mvc.perform(get(PATH, "nope", UUID.randomUUID()).with(actor(ta, "TA")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"));
    mvc.perform(get(PATH, lab, "nope").with(actor(ta, "TA")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"));
  }

  @Test
  void noTokenIsUnauthorized() throws Exception {
    mvc.perform(get(PATH, lab, UUID.randomUUID())).andExpect(status().isUnauthorized());
  }

  private UUID lab(UUID classId) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at)
            values (?, ?, 'Sort', now() - interval '2 days', now() - interval '1 hour')
            """)
        .params(id, classId)
        .update();
    return id;
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role, display_name) values (?, ?, ?)")
        .params(id, role, role + " " + id.toString().substring(0, 4))
        .update();
    return id;
  }

  /** {@code secondsAgo} before now; negative means in the future of the deadline (1 h ago). */
  private UUID submission(UUID labId, String code, int secondsAgo) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into submissions
              (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
            values (?, ?, ?, ?, ?, ?, now() - ? * interval '1 second')
            """)
        .params(id, labId, alice, id.toString(), code, code.length(), secondsAgo)
        .update();
    return id;
  }

  private static RequestPostProcessor actor(UUID id, String role) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", role));
  }
}

package com.leetkob.backend.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** {@code costCapUsd} of docs/contract/lab-authoring.md 1.1.0 (T135). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LabCostCapContractTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID ta;
  private UUID student;
  private UUID classId;

  @BeforeEach
  void seed() {
    jdbc.sql(
            "truncate model_calls, submissions, labs, class_members, class_tas, classes, users"
                + " cascade")
        .update();
    ta = UUID.randomUUID();
    student = UUID.randomUUID();
    classId = UUID.randomUUID();
    jdbc.sql("insert into users (id, role) values (?, 'TA'), (?, 'STUDENT')")
        .params(ta, student)
        .update();
    jdbc.sql("insert into classes (id, name) values (?, 'Cost cap')").param(classId).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classId, ta).update();
    jdbc.sql("insert into class_members values (?, ?)").params(classId, student).update();
  }

  @ParameterizedTest
  @CsvSource({"0, 0", "0.0, 0", "0.0001, 0.0001", "0.01, 0.01", "1e-3, 0.001", "10, 10"})
  void validCapIsStoredAndShownToTheTa(String sent, double shown) throws Exception {
    UUID lab =
        created(
            create("\"costCapUsd\": " + sent + ",")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.costCapUsd").value(shown)));
    assertThat(storedCap(lab)).isEqualByComparingTo(new BigDecimal(sent));
    mvc.perform(get("/labs/{labId}", lab).with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.costCapUsd").value(shown));
  }

  @Test
  void omittedCapIsStoredAndShownAsNull() throws Exception {
    UUID lab =
        created(
            create("")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.costCapUsd").hasJsonPath())
                .andExpect(jsonPath("$.costCapUsd").value(nullValue())));
    assertThat(storedCap(lab)).isNull();
    mvc.perform(get("/labs/{labId}", lab).with(actor(ta, "TA")))
        .andExpect(jsonPath("$.costCapUsd").hasJsonPath())
        .andExpect(jsonPath("$.costCapUsd").value(nullValue()));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"-0.0001", "10.0001", "11", "0.00001", "1e400", "\"1\"", "\"\"", "true", "null"})
  void invalidCapIsRejectedByNameAndWritesNothing(String sent) throws Exception {
    create("\"costCapUsd\": " + sent + ",")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"))
        .andExpect(jsonPath("$.errors.length()").value(1))
        .andExpect(jsonPath("$.errors[0].field").value("costCapUsd"));
    assertThat(jdbc.sql("select count(*) from labs").query(Integer.class).single()).isZero();
  }

  @Test
  void studentsNeverReceiveTheCap() throws Exception {
    for (String cap : new String[] {"\"costCapUsd\": 0.01,", ""}) {
      UUID lab = created(create(cap).andExpect(status().isCreated()));
      mvc.perform(get("/labs/{labId}", lab).with(actor(student, "STUDENT")))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.memoryMb").value(256))
          .andExpect(jsonPath("$.costCapUsd").doesNotHaveJsonPath());
    }
  }

  private ResultActions create(String capMember) throws Exception {
    Instant now = Instant.now();
    String body =
        """
        {%s "title": "Sort", "statementMd": "# Sort", "opensAt": "%s", "dueAt": "%s",
         "tests": [{"input": "1", "expectedOutput": "1"}]}
        """
            .formatted(capMember, now.minus(1, ChronoUnit.DAYS), now.plus(1, ChronoUnit.DAYS));
    return mvc.perform(
        post("/classes/{classId}/labs", classId)
            .with(actor(ta, "TA"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static UUID created(ResultActions result) {
    String location = result.andReturn().getResponse().getHeader("Location");
    return UUID.fromString(location.substring("/labs/".length()));
  }

  private BigDecimal storedCap(UUID lab) {
    return jdbc.sql("select cost_cap_usd from labs where id = ?")
        .param(lab)
        .query((rs, n) -> rs.getBigDecimal(1))
        .list()
        .getFirst();
  }

  private static RequestPostProcessor actor(UUID id, String role) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", role));
  }
}

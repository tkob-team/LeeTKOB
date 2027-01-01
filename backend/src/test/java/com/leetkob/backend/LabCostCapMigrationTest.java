package com.leetkob.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** V11 adds the optional cost cap of a lab without touching labs written by older code. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LabCostCapMigrationTest {

  @Autowired private JdbcClient jdbc;

  private UUID lab;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, classes, users cascade").update();
    UUID classId = UUID.randomUUID();
    lab = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Cost cap')").param(classId).update();
    // The insert of an application that does not know the column.
    jdbc.sql(
            """
            insert into labs (id, class_id, opens_at, due_at)
            values (?, ?, now() - interval '1 day', now() + interval '1 day')
            """)
        .params(lab, classId)
        .update();
  }

  @Test
  void v11IsAppliedAndOlderInsertsLeaveTheCapNull() {
    assertThat(
            jdbc.sql("select success from flyway_schema_history where version = '11'")
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(
            jdbc.sql("select cost_cap_usd is null from labs where id = ?")
                .param(lab)
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "0.0001", "10"})
  void acceptsTheWholeRange(String cap) {
    setCap(cap);
    assertThat(
            jdbc.sql("select cost_cap_usd from labs where id = ?")
                .param(lab)
                .query(BigDecimal.class)
                .single())
        .isEqualByComparingTo(cap);
  }

  @ParameterizedTest
  @ValueSource(strings = {"-0.0001", "10.0001", "NaN"})
  void rejectsValuesOutsideTheRange(String cap) {
    assertThatThrownBy(() -> setCap(cap)).isInstanceOf(DataIntegrityViolationException.class);
  }

  private void setCap(String cap) {
    jdbc.sql("update labs set cost_cap_usd = cast(? as numeric) where id = ?")
        .params(cap, lab)
        .update();
  }
}

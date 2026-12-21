package com.leetkob.backend.version;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** {@code GET /version}, as specified in docs/contract/get-version.md. */
@SpringBootTest(
    properties = {
      "leetkob.version.commit=" + VersionContractTest.SHA,
      "leetkob.version.built-at=" + VersionContractTest.BUILT_AT
    })
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class VersionContractTest {

  static final String SHA = "0123456789abcdef0123456789abcdef01234567";
  static final String BUILT_AT = "2026-12-21T03:04:05Z";

  @Autowired private MockMvc mvc;

  @Test
  void anonymousRequestGetsCommitAndBuildTime() throws Exception {
    mvc.perform(get("/version"))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.commit").value(SHA))
        .andExpect(jsonPath("$.builtAt").value(BUILT_AT))
        .andExpect(jsonPath("$.length()").value(2));
  }

  @Test
  void otherMethodsStayClosed() throws Exception {
    mvc.perform(post("/version")).andExpect(status().isUnauthorized());
  }
}

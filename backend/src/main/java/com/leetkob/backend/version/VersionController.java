package com.leetkob.backend.version;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /version}: the commit and build time of the running image, without login. The values
 * come from the GIT_SHA and BUILT_AT build arguments (deploy/backend.Dockerfile).
 */
@RestController
class VersionController {

  private final Version version;

  VersionController(
      @Value("${leetkob.version.commit}") String commit,
      @Value("${leetkob.version.built-at}") String builtAt) {
    this.version = new Version(commit, builtAt);
  }

  @GetMapping("/version")
  ResponseEntity<Version> version() {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(version);
  }

  record Version(String commit, String builtAt) {}
}

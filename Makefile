# Quality gates. Targets never modify files; each runs backend, checker and
# frontend and exits non-zero if any of them fails. The frontend needs its
# dependencies installed once with `cd frontend && npm ci`.
# SERVICES limits a target to some services, e.g. `make test SERVICES="backend checker"`.
# SERVICES=none runs nothing; an empty or unknown value is an error, never a silent pass.

SHELL := /bin/bash
.SHELLFLAGS := -c

MVN := sh ./mvnw -B -ntp
UV  := uv run --locked
NPM := npm run --silent

ALL_SERVICES := backend checker frontend
SERVICES ?= $(ALL_SERVICES)

ifeq ($(strip $(SERVICES)),)
$(error SERVICES is empty; use SERVICES=none to run nothing)
endif
ifneq ($(strip $(SERVICES)),none)
ifneq ($(filter-out $(ALL_SERVICES),$(SERVICES)),)
$(error unknown SERVICES: $(filter-out $(ALL_SERVICES),$(SERVICES)); use some of "$(ALL_SERVICES)", or none alone)
endif
endif

.PHONY: lint format-check typecheck test

# run_in <service> <cmd>: one line of run_all, empty when the service is not selected.
run_in = $(if $(filter $(1),$(SERVICES)),echo ">> $(1): $(2)"; (cd $(1) && $(2)) || rc=1;)

# run_all <backend-cmd> <checker-cmd> <frontend-cmd>: run the selected ones, fail if any failed.
define run_all
	@rc=0; \
	$(if $(filter none,$(SERVICES)),echo ">> no service selected";) \
	$(call run_in,backend,$(1)) \
	$(call run_in,checker,$(2)) \
	$(call run_in,frontend,$(3)) \
	exit $$rc
endef

lint:
	$(call run_all,$(MVN) checkstyle:check,$(UV) ruff check --no-fix .,$(NPM) lint)

format-check:
	$(call run_all,$(MVN) spotless:check,$(UV) ruff format --check .,$(NPM) format:check)

typecheck:
	$(call run_all,$(MVN) test-compile,$(UV) mypy --strict,$(NPM) typecheck)

# The frontend leg also runs the load script's tests (load/run.test.mjs, Node only).
test:
	$(call run_all,$(MVN) test,$(UV) pytest,$(NPM) test && node --test ../load/run.test.mjs)

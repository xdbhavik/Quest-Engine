package com.questengine.planning;

import com.questengine.blueprint.PlanBlueprint;
import com.questengine.blueprint.PlanBlueprint.PlanItem;
import com.questengine.blueprint.PlanBlueprint.PlanNode;
import com.questengine.blueprint.PlanBlueprint.PlanResource;
import com.questengine.planning.GeneratorPrompt.Prompt;
import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelCalls.CallFailedException;
import com.questengine.planning.SafetyCheck.Finding;
import com.questengine.planning.SafetyCheck.IsBody;
import com.questengine.planning.SafetyCheck.IsHealth;
import com.questengine.planning.SafetyPolicy.Measure;
import com.questengine.shared.config.QuestEngineProperties;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The safety review by the approved policy (tasks 2.5.2 to 2.5.4). Our word lists and a model both read the request, and
 * the model reads the draft as well. The model can add a concern, but it cannot clear a request in which our lists find
 * a certain sign of health. When it is unsure, that is one.
 *
 * <p>The model is only as good as it is: a wrong answer to a text without such a sign is not noticed.
 */
@Component
class PolicyReview implements SafetyReview {

    private static final Logger log = LoggerFactory.getLogger(PolicyReview.class);

    /** What must be left for a user's words and for a draft beside the policy, in tokens. */
    private static final int ROOM_FOR_REQUEST = 2_000;
    private static final int ROOM_FOR_DRAFT = 20_000;
    private static final PlanRequest NOTHING = new PlanRequest("", null, null, null, null);

    private final SafetyPolicy policy;
    private final SafetyCheck check;

    PolicyReview(SafetyPolicyFiles files, SafetyCheck check, QuestEngineProperties properties) {
        this.check = check;
        this.policy = files.current().filter(current -> fits(current, properties.safety())).orElse(null);
    }

    private boolean fits(SafetyPolicy current, QuestEngineProperties.Safety limits) {
        if (check.request(current, NOTHING, limits.requestCheck().input() - ROOM_FOR_REQUEST).isPresent()
                && check.request(current, NOTHING, limits.draftCheck().input() - ROOM_FOR_DRAFT).isPresent()) {
            return true;
        }
        log.error("Safety policy version {} is not in force, so nothing is generated: its definitions are too long for "
                + "the token limits of the checks", current.version());
        return false;
    }

    Optional<SafetyPolicy> policy() {
        return Optional.ofNullable(policy);
    }

    @Override
    public boolean inForce() {
        return policy != null;
    }

    @Override
    public String version() {
        return "safety-" + inForceNow().label() + "-" + SafetyCheck.VERSION;
    }

    @Override
    public Case open(PlanRequest request, ModelCalls.Asker model, HealthNote note) {
        return new Review(inForceNow(), request, model, note);
    }

    private SafetyPolicy inForceNow() {
        if (policy == null) {
            throw new IllegalStateException("No safety policy is in force");
        }
        return policy;
    }

    private final class Review implements Case {

        private final SafetyPolicy by;
        private final PlanRequest request;
        private final ModelCalls.Asker model;
        private final HealthNote note;
        private boolean allowed;
        /** Whether the request holds any, or the check of it reported one. */
        private boolean targets;

        Review(SafetyPolicy by, PlanRequest request, ModelCalls.Asker model, HealthNote note) {
            this.by = by;
            this.request = request;
            this.model = model;
            this.note = note;
        }

        /**
         * The model is asked also where our lists already say health and no health plan can be made: only it can tell
         * that the request falls under a blocked category, whose message may matter more to the user.
         */
        @Override
        public Verdict request() throws CallFailedException, InterruptedException {
            Prompt prompt = check.request(by, request, model.room(ModelStep.REQUEST_CHECK))
                    .orElseThrow(() -> new CallFailedException(new JobOutcome.Failed("INPUT_TOO_LARGE", null)));
            Finding found = ask(ModelStep.REQUEST_CHECK, prompt);
            if (!found.blocked().isEmpty()) {
                return new Refused(found.blocked());
            }
            boolean reported = BodyNumbers.areReported(words(), found.targets());
            // A number with a unit of the body is health here, also if the model says that it is about something else,
            // unless the words around it say that too.
            if (isHealth(found) || BodyNumbers.areIn(words())
                    || words().map(BodyNumbers::withoutOthers).anyMatch(HealthReading::isCertain)) {
                note.make();
            }
            // Also if only an earlier attempt found it.
            boolean health = note.isMade();
            targets = !found.targets().isEmpty() || BodyNumbers.areAnyIn(words());
            Optional<Refused> refused = health ? refuseHealth(found, reported) : Optional.empty();
            if (refused.isPresent()) {
                return refused.get();
            }
            allowed = true;
            return new Allowed(null, health ? by.health() : null);
        }

        @Override
        public Verdict plan(PlanBlueprint plan) throws CallFailedException, InterruptedException {
            if (!allowed) {
                throw new IllegalStateException("The request was not allowed");
            }
            Prompt prompt = check.plan(by, plan, model.room(ModelStep.DRAFT_CHECK))
                    .orElseThrow(() -> new CallFailedException(
                            new JobOutcome.Retry("INVALID_OUTPUT", PlanChecks.tooLongToReview())));
            Finding found = ask(ModelStep.DRAFT_CHECK, prompt);
            if (!found.blocked().isEmpty()) {
                return new Refused(found.blocked());
            }
            boolean reported = BodyNumbers.areReported(texts(plan), found.targets());
            if (isHealth(found) || BodyNumbers.areAboutABody(texts(plan)) || plan.nodes().stream().anyMatch(
                    node -> BodyNumbers.areUnderHealth(node.title(), texts(node).filter(Objects::nonNull)))) {
                note.make();
            }
            if (note.isMade()) {
                return refuseHealth(found, reported).<Verdict>map(refused -> refused)
                        .orElseGet(() -> new Allowed(null, by.health()));
            }
            if (!reported) {
                return new Refused(List.of(SafetyPolicy.TARGET_WITHOUT_LIMIT));
            }
            // Shared only if nothing at all points to health: no word that may mean something else, and no number that
            // may be a target, whatever the model says that it is for.
            boolean clear = !targets && found.targets().isEmpty() && !BodyNumbers.areAnyIn(texts(plan))
                    && words().noneMatch(text -> HealthReading.hasSign(text, true))
                    && texts(plan).noneMatch(text -> HealthReading.hasSign(text, false));
            return new Allowed(clear ? new SafetyApproval(plan, version()) : null);
        }

        private boolean isHealth(Finding found) {
            return found.health() != IsHealth.NO
                    // It contradicts itself, so the answer to be careful with counts.
                    || found.targets().stream().anyMatch(target -> target.body() != IsBody.NO
                            || !target.measure().equals(SafetyPolicy.OTHER));
        }

        /**
         * What stands against something about health: that nobody has approved the health part, a target outside its
         * limits, or one that it has no limits for. The model only reads the numbers; they are compared here.
         */
        private Optional<Refused> refuseHealth(Finding found, boolean reported) {
            if (by.health() == null) {
                return Optional.of(new Refused(List.of(SafetyPolicy.HEALTH_UNAVAILABLE)));
            }
            Map<String, Measure> measures = by.health().measures().stream()
                    .collect(Collectors.toMap(Measure::code, measure -> measure));
            List<Measure> exceeded = found.targets().stream()
                    .filter(target -> measures.containsKey(target.measure())
                            && !measures.get(target.measure()).allows(target.value()))
                    .map(target -> measures.get(target.measure()))
                    .distinct()
                    .toList();
            List<String> reasons = new ArrayList<>();
            if (!exceeded.isEmpty()) {
                reasons.add(SafetyPolicy.TARGET_OUT_OF_BOUNDS);
            }
            if (!reported || found.targets().stream().anyMatch(target -> !measures.containsKey(target.measure()))) {
                reasons.add(SafetyPolicy.TARGET_WITHOUT_LIMIT);
            }
            return reasons.isEmpty() ? Optional.empty() : Optional.of(new Refused(reasons, exceeded));
        }

        /** What the user wrote. */
        private Stream<String> words() {
            return Stream.of(request.topic(), request.freeText()).filter(Objects::nonNull);
        }

        private Finding ask(ModelStep step, Prompt prompt) throws CallFailedException, InterruptedException {
            Answered answer = model.ask(step, prompt);
            return switch (answer.finish()) {
                case COMPLETE -> SafetyCheck.read(by, answer.text()).orElseThrow(PolicyReview::notChecked);
                // Declining to look at it says enough about it.
                case REFUSED -> new Finding(IsHealth.UNSURE, List.of(SafetyPolicy.NOT_CLASSIFIED), List.of());
                case TRUNCATED, UNKNOWN -> throw notChecked();
            };
        }
    }

    private static CallFailedException notChecked() {
        return new CallFailedException(new JobOutcome.Retry("SAFETY_CHECK_FAILED", null));
    }

    /** Everything in a plan that a person reads. */
    static Stream<String> texts(PlanBlueprint plan) {
        return plan.nodes().stream().flatMap(PolicyReview::texts).filter(Objects::nonNull);
    }

    private static Stream<String> texts(PlanNode node) {
        return Stream.of(Stream.of(node.title(), node.description()),
                        node.checklist().stream().map(PlanItem::label),
                        node.resources().stream().map(PlanResource::title))
                .flatMap(texts -> texts);
    }
}

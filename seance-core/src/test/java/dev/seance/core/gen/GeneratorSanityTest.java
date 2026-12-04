package dev.seance.core.gen;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.seance.core.ast.BinaryOp;
import dev.seance.core.ast.Condition;
import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Expression;
import dev.seance.core.ast.If;
import dev.seance.core.ast.Not;
import dev.seance.core.ast.And;
import dev.seance.core.ast.Or;
import dev.seance.core.ast.Perform;
import dev.seance.core.ast.Program;
import dev.seance.core.ast.Relational;
import dev.seance.core.ast.SignCondition;
import dev.seance.core.ast.Statement;
import dev.seance.core.ast.UnaryMinus;
import dev.seance.core.semantic.Validator;

/** Task 14.1: generated programs are valid and, across a sample, use every statement form. */
class GeneratorSanityTest {

    private final Set<String> forms = new HashSet<>();

    @Test
    void generatedProgramsAreValidAndCoverEveryForm() {
        for (long seed = 0; seed < 300; seed++) {
            Program p = ProgramArbitraries.program(seed);
            assertThat(new Validator().validate(p)).isSameAs(p);
            p.workingStorage().forEach(this::data);
            p.leadingStatements().forEach(this::statement);
            p.paragraphs().forEach(para -> para.statements().forEach(this::statement));
        }
        assertThat(forms).contains(
                "Move", "AddTo", "AddGiving", "SubtractFrom", "SubtractGiving", "MultiplyBy", "MultiplyGiving",
                "DivideInto", "DivideIntoGiving", "DivideByGiving", "Compute", "If", "Display", "Accept", "StopRun",
                "Goback", "Continue",
                "Perform out PerformOnce", "Perform out PerformTimes", "Perform out PerformUntil",
                "Perform out PerformVarying", "Perform inline PerformTimes", "Perform inline PerformUntil",
                "Perform inline PerformVarying",
                "ADD", "SUB", "MUL", "DIV", "POW", "UnaryMinus",
                "Relational", "SignCondition", "Not", "And", "Or",
                "group", "level 77", "NumericValue", "StringValue", "FigurativeValue");
    }

    private void data(DataItem d) {
        if (d.isGroup()) {
            forms.add("group");
        }
        if (d.level() == 77) {
            forms.add("level 77");
        }
        d.value().ifPresent(v -> forms.add(v.getClass().getSimpleName()));
        d.children().forEach(this::data);
    }

    private void statement(Statement s) {
        forms.add(s.getClass().getSimpleName());
        switch (s) {
            case If i -> {
                condition(i.condition());
                i.thenBranch().forEach(this::statement);
                i.elseBranch().forEach(this::statement);
            }
            case Perform p -> {
                forms.add("Perform " + (p.isInline() ? "inline " : "out ") + p.kind().getClass().getSimpleName());
                p.inlineBody().forEach(this::statement);
            }
            case dev.seance.core.ast.Compute c -> expression(c.expr());
            default -> {
            }
        }
    }

    private void condition(Condition c) {
        forms.add(c.getClass().getSimpleName());
        switch (c) {
            case Relational r -> {
                expression(r.left());
                expression(r.right());
            }
            case SignCondition sc -> expression(sc.operand());
            case Not n -> condition(n.inner());
            case And a -> List.of(a.left(), a.right()).forEach(this::condition);
            case Or o -> List.of(o.left(), o.right()).forEach(this::condition);
        }
    }

    private void expression(Expression e) {
        if (e instanceof BinaryOp b) {
            forms.add(b.op().name());
            expression(b.left());
            expression(b.right());
        } else if (e instanceof UnaryMinus u) {
            forms.add("UnaryMinus");
            expression(u.operand());
        }
    }

    @Test
    void fractionOnlyAcceptTargetsAreRare() {
        int acceptTargets = 0;
        int fractionOnlyAccept = 0;
        int otherNumeric = 0;
        int fractionOnlyOther = 0;
        for (long seed = 0; seed < 5_000; seed++) {
            Program p = ProgramArbitraries.program(seed);
            java.util.Map<String, dev.seance.core.ast.NumericPic> numericItems = new java.util.HashMap<>();
            p.workingStorage().forEach(d -> collectNumeric(d, numericItems));
            Set<String> accepted = new HashSet<>();
            List<String> targets = new java.util.ArrayList<>();
            p.leadingStatements().forEach(st -> collectAccepts(st, targets));
            p.paragraphs().forEach(para -> para.statements().forEach(st -> collectAccepts(st, targets)));
            for (String target : targets) {
                accepted.add(target);
                acceptTargets++;
                dev.seance.core.ast.NumericPic pic = numericItems.get(target);
                if (pic != null && pic.intDigits() == 0) {
                    fractionOnlyAccept++;
                }
            }
            for (var entry : numericItems.entrySet()) {
                if (!accepted.contains(entry.getKey())) {
                    otherNumeric++;
                    if (entry.getValue().intDigits() == 0) {
                        fractionOnlyOther++;
                    }
                }
            }
        }
        assertThat(acceptTargets).as("ACCEPT statements measured").isGreaterThanOrEqualTo(1_000);
        assertThat(fractionOnlyAccept * 100).as("fraction-only ACCEPT targets").isLessThanOrEqualTo(acceptTargets);
        assertThat(fractionOnlyOther * 100).as("fraction-only items elsewhere").isGreaterThanOrEqualTo(otherNumeric);
    }

    private static void collectNumeric(DataItem item, java.util.Map<String, dev.seance.core.ast.NumericPic> out) {
        item.pic().ifPresent(pic -> {
            if (pic instanceof dev.seance.core.ast.NumericPic n) {
                out.put(item.name(), n);
            }
        });
        item.children().forEach(c -> collectNumeric(c, out));
    }

    private static void collectAccepts(Statement s, List<String> out) {
        switch (s) {
            case dev.seance.core.ast.Accept a -> out.add(a.target().name());
            case If i -> {
                i.thenBranch().forEach(st -> collectAccepts(st, out));
                i.elseBranch().forEach(st -> collectAccepts(st, out));
            }
            case Perform p -> p.inlineBody().forEach(st -> collectAccepts(st, out));
            default -> {
            }
        }
    }
}
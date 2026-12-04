package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.lang.model.SourceVersion;

import dev.seance.core.ast.DataItem;
import dev.seance.core.ast.Paragraph;
import dev.seance.core.ast.Program;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Feature: java-translator, Property 7: NameMapper results are valid, distinct and deterministic. */
class NameMapperProperties {

    /** Parts that collide often once camel-cased: same letters, digits, keywords, reserved members, types. */
    private static final List<String> PARTS = List.of(
            "A", "B", "X", "WS", "1", "2", "A1", "CLASS", "INT", "NEW", "RUN", "MAIN", "TO", "STRING", "HASH", "CODE",
            "PROCEDURE", "START", "SIZE", "ERROR", "OBJECT", "VAR", "TRUE", "WAIT", "I", "MAX", "SUM", "7", "ZERO");

    @Provide
    Arbitrary<String> cobolName() {
        Arbitrary<String> part = Arbitraries.of(PARTS);
        Arbitrary<String> separator = Arbitraries.of("-", "--");
        return part.list().ofMinSize(1).ofMaxSize(3).flatMap(parts ->
                separator.list().ofSize(parts.size()).map(seps -> {
                    StringBuilder sb = new StringBuilder(parts.get(0));
                    for (int k = 1; k < parts.size(); k++) {
                        sb.append(seps.get(k)).append(parts.get(k));
                    }
                    return sb.toString();
                }));
    }

    /** Distinct COBOL names, split into data names and paragraph names (data names are unique program-wide). */
    record Names(String programId, List<String> data, List<String> paragraphs) {
    }

    @Provide
    Arbitrary<Names> names() {
        return cobolName().list().ofMinSize(1).ofMaxSize(25).uniqueElements().flatMap(all ->
                Arbitraries.integers().between(0, all.size()).flatMap(split ->
                        cobolName().map(id -> new Names(id, all.subList(0, split), all.subList(split, all.size())))));
    }

    private static Program program(Names n) {
        List<DataItem> data = n.data().stream().map(NameMapperTest::item).toList();
        List<Paragraph> paragraphs = n.paragraphs().stream().map(NameMapperTest::paragraph).toList();
        return new Program(n.programId(), data, List.of(), paragraphs, 1);
    }

    /** Feature: java-translator, Property 7. */
    @Property
    void resultsAreValidDistinctAndStable(@ForAll("names") Names names) {
        Program program = program(names);
        JavaNames result = new NameMapper().map(program);

        List<String> javaNames = new ArrayList<>();
        javaNames.addAll(result.nameMap().values());
        assertThat(javaNames).hasSize(names.data().size() + names.paragraphs().size());

        for (String name : javaNames) {
            assertThat(SourceVersion.isIdentifier(name)).as(name).isTrue();
            assertThat(SourceVersion.isKeyword(name, SourceVersion.RELEASE_21)).as(name).isFalse();
            assertThat(name).matches("[A-Za-z][A-Za-z0-9_]*");
            assertThat(JavaNames.RESERVED_MEMBERS).doesNotContain(name);
        }
        Set<String> distinct = new HashSet<>(javaNames);
        assertThat(distinct).as("distinct COBOL names map to distinct Java names").hasSameSizeAs(javaNames);

        String className = result.className();
        assertThat(SourceVersion.isIdentifier(className)).isTrue();
        assertThat(NameMapper.RESERVED_TYPES).doesNotContain(className);

        JavaNames again = new NameMapper().map(program);
        assertThat(again.nameMap()).isEqualTo(result.nameMap());
        assertThat(again.className()).isEqualTo(className);
        assertThat(again.warnings()).isEqualTo(result.warnings());

        // Every data name and paragraph name is in the map, and the lookups agree with it.
        for (String d : names.data()) {
            assertThat(result.field(d)).isEqualTo(result.nameMap().get(d));
        }
        for (String p : names.paragraphs()) {
            assertThat(result.method(p)).isEqualTo(result.nameMap().get(p));
        }
    }

    /** Local names never clash with the chosen field and method names. */
    @Property
    void localNamesDifferFromEveryMember(@ForAll("names") Names names) {
        JavaNames result = new NameMapper().map(program(names));
        Set<String> members = new HashSet<>(result.nameMap().values());
        members.addAll(JavaNames.RESERVED_MEMBERS);
        List<String> counters = new ArrayList<>();
        for (int k = 0; k < 8; k++) {
            String counter = result.locals().counter();
            counters.add(counter);
            assertThat(members).doesNotContain(counter, result.locals().limit(counter));
        }
        assertThat(counters).doesNotHaveDuplicates();
    }

    @Example
    void denseCollisionSample() {
        Names names = new Names("STRING",
                List.of("A-1", "A1", "CLASS", "CLASS-", "RUN", "RUN-2", "MAIN", "TO-STRING"),
                List.of("A--1", "WS-X", "WS--X", "7", "A1-1"));
        JavaNames result = new NameMapper().map(program(names));
        assertThat(result.nameMap().values()).doesNotHaveDuplicates();
        assertThat(result.className()).isEqualTo("StringProgram");
    }
}

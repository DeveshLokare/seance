package dev.seance.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

class BuildStructureTest {

    private static Document parse(Path pom) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setNamespaceAware(false);
        return factory.newDocumentBuilder().parse(pom.toFile());
    }

    private static Element child(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(name)) {
                return e;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> out = new ArrayList<>();
        if (parent == null) {
            return out;
        }
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(name)) {
                out.add(e);
            }
        }
        return out;
    }

    private static String text(Element parent, String name) {
        Element e = child(parent, name);
        return e == null ? null : e.getTextContent().trim();
    }

    /** Direct project dependencies (not dependencyManagement). */
    private static List<Element> projectDependencies(Document doc) {
        return children(child(doc.getDocumentElement(), "dependencies"), "dependency");
    }

    @Test
    void parentPomDeclaresModulesPackagingAndRelease() throws Exception {
        Element project = parse(RepoPaths.root().resolve("pom.xml")).getDocumentElement();

        assertThat(text(project, "packaging")).isEqualTo("pom");
        List<String> modules = children(child(project, "modules"), "module").stream()
                .map(e -> e.getTextContent().trim()).toList();
        assertThat(modules).containsExactly("seance-runtime", "seance-core", "seance-web");
        assertThat(text(child(project, "properties"), "maven.compiler.release")).isEqualTo("21");
    }

    @Test
    void parentPomManagesTestLibrariesAndSpringBootBom() throws Exception {
        Element project = parse(RepoPaths.root().resolve("pom.xml")).getDocumentElement();
        List<Element> managed = children(child(child(project, "dependencyManagement"), "dependencies"), "dependency");

        assertThat(managed).anySatisfy(d -> {
            assertThat(text(d, "groupId")).isEqualTo("org.junit");
            assertThat(text(d, "artifactId")).isEqualTo("junit-bom");
            assertThat(text(d, "scope")).isEqualTo("import");
        });
        assertThat(managed).anySatisfy(d -> {
            assertThat(text(d, "groupId")).isEqualTo("org.assertj");
            assertThat(text(d, "artifactId")).isEqualTo("assertj-core");
        });
        assertThat(managed).anySatisfy(d -> {
            assertThat(text(d, "groupId")).isEqualTo("net.jqwik");
            assertThat(text(d, "artifactId")).isEqualTo("jqwik");
        });
        assertThat(managed).anySatisfy(d -> {
            assertThat(text(d, "groupId")).isEqualTo("org.springframework.boot");
            assertThat(text(d, "artifactId")).isEqualTo("spring-boot-dependencies");
            assertThat(text(d, "type")).isEqualTo("pom");
            assertThat(text(d, "scope")).isEqualTo("import");
        });
    }

    @Test
    void runtimeModuleHasOnlyTestDependencies() throws Exception {
        Document doc = parse(RepoPaths.root().resolve("seance-runtime/pom.xml"));
        assertThat(projectDependencies(doc)).allSatisfy(d -> assertThat(text(d, "scope")).isEqualTo("test"));
    }

    @Test
    void coreModuleHasNoSpringAndRuntimeOnlyAtTestScope() throws Exception {
        Document doc = parse(RepoPaths.root().resolve("seance-core/pom.xml"));
        List<Element> deps = projectDependencies(doc);
        assertThat(deps).noneSatisfy(d -> assertThat(text(d, "groupId")).startsWith("org.springframework"));
        assertThat(deps).filteredOn(d -> "seance-runtime".equals(text(d, "artifactId")))
                .singleElement()
                .satisfies(d -> assertThat(text(d, "scope")).isEqualTo("test"));
    }

    @Test
    void webModuleDependsOnCore() throws Exception {
        Document doc = parse(RepoPaths.root().resolve("seance-web/pom.xml"));
        assertThat(projectDependencies(doc)).anySatisfy(d -> assertThat(text(d, "artifactId")).isEqualTo("seance-core"));
    }

    @Test
    void coreModulePublishesTheTestJar() throws Exception {
        Document doc = parse(RepoPaths.root().resolve("seance-core/pom.xml"));
        List<Element> plugins = children(child(child(doc.getDocumentElement(), "build"), "plugins"), "plugin");
        assertThat(plugins).filteredOn(p -> "maven-jar-plugin".equals(text(p, "artifactId")))
                .singleElement()
                .satisfies(p -> assertThat(children(child(p, "executions"), "execution"))
                        .flatMap(e -> children(child(e, "goals"), "goal"))
                        .extracting(g -> g.getTextContent().trim())
                        .contains("test-jar"));
    }

    @Test
    void webModuleUsesRuntimeAndCoreTestJarAtTestScopeOnly() throws Exception {
        List<Element> deps = projectDependencies(parse(RepoPaths.root().resolve("seance-web/pom.xml")));
        assertThat(deps).filteredOn(d -> "seance-runtime".equals(text(d, "artifactId")))
                .singleElement()
                .satisfies(d -> assertThat(text(d, "scope")).isEqualTo("test"));
        assertThat(deps).filteredOn(d -> "seance-core".equals(text(d, "artifactId")) && "test-jar".equals(text(d, "type")))
                .singleElement()
                .satisfies(d -> assertThat(text(d, "scope")).isEqualTo("test"));
        assertThat(deps).filteredOn(d -> "seance-core".equals(text(d, "artifactId")) && text(d, "type") == null)
                .singleElement()
                .satisfies(d -> assertThat(text(d, "scope")).isNull());
    }

    @Test
    void webModuleHasOnlyAllowedDependencies() throws Exception {
        List<Element> deps = projectDependencies(parse(RepoPaths.root().resolve("seance-web/pom.xml")));
        // tech.md: Spring Boot starters, JUnit 5, AssertJ, jqwik, Jackson, SLF4J, plus the project's own modules.
        assertThat(deps).allSatisfy(d -> {
            String group = text(d, "groupId");
            String artifact = text(d, "artifactId");
            boolean allowed = group.equals("dev.seance")
                    || (group.equals("org.springframework.boot") && artifact.startsWith("spring-boot-starter"))
                    || group.startsWith("org.junit")
                    || (group.equals("org.assertj") && artifact.equals("assertj-core"))
                    || group.equals("net.jqwik")
                    || group.startsWith("com.fasterxml.jackson")
                    || group.equals("org.slf4j");
            assertThat(allowed).as(group + ":" + artifact).isTrue();
        });
    }

    @Test
    void gitignoreHasRequiredPatternsAndKeepsKiroTracked() throws IOException {
        List<String> lines = Files.readAllLines(RepoPaths.root().resolve(".gitignore")).stream()
                .map(String::trim).toList();
        assertThat(lines).contains("target/", ".idea/", "*.iml", ".classpath", ".project", ".settings/",
                ".vscode/", "*.class", ".DS_Store", "Thumbs.db");
        assertThat(lines).filteredOn(l -> !l.startsWith("#") && !l.startsWith("!"))
                .noneMatch(l -> l.contains(".kiro") || l.equals("*") || l.equals(".*") || l.equals(".*/"));
    }

    @Test
    void kiroNotesHasHeadingsInOrder() throws IOException {
        List<String> headings = Files.readAllLines(RepoPaths.root().resolve("KIRO_NOTES.md")).stream()
                .filter(l -> l.startsWith("## "))
                .map(l -> l.substring(3).trim())
                .toList();
        assertThat(headings).containsSubsequence("Spec-driven development", "Steering", "Hooks",
                "Property-based testing: bugs caught", "MCP");
        assertThat(headings.subList(0, 5)).containsExactly("Spec-driven development", "Steering", "Hooks",
                "Property-based testing: bugs caught", "MCP");
    }
}

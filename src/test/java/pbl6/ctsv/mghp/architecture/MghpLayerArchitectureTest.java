package pbl6.ctsv.mghp.architecture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/** Guards source dependencies; HTTP and SQL tests verify runtime behavior separately. */
class MghpLayerArchitectureTest {

    private static final Path ROOT = Path.of("src/main/java/pbl6/ctsv/mghp");

    private static final List<Source> SOURCES = readSources();

    private record Source(Path path, String layer, CompilationUnitTree tree) {
    }

    private static List<Source> readSources() {
        try (var manager = ToolProvider.getSystemJavaCompiler().getStandardFileManager(null, null, null);
                var paths = Files.walk(ROOT)) {
            var files = paths.filter(path -> path.toString().endsWith(".java")).toList();
            var task = (JavacTask) ToolProvider.getSystemJavaCompiler()
                .getTask(null, manager, null, List.of("-proc:none"), null, manager.getJavaFileObjectsFromPaths(files));
            var sources = new ArrayList<Source>();
            for (var tree : task.parse()) {
                var path = Path.of(tree.getSourceFile().toUri());
                String layer = tree.getPackageName().toString().substring("pbl6.ctsv.mghp.".length()).split("\\.")[0];
                sources.add(new Source(path, layer, tree));
            }
            return List.copyOf(sources);
        }
        catch (IOException failure) {
            throw new IllegalStateException("Cannot inspect MGHP source boundaries", failure);
        }
    }

    private void rejectImports(Set<String> layers, String forbidden, String explanation) {
        var violations = new ArrayList<String>();
        var pattern = Pattern.compile(forbidden);
        for (var source : SOURCES) {
            if (!layers.contains(source.layer()))
                continue;
            for (var dependency : source.tree().getImports()) {
                if (pattern.matcher(dependency.getQualifiedIdentifier().toString()).find()) {
                    violations.add(source.path().getFileName() + ": " + dependency.getQualifiedIdentifier());
                }
            }
        }
        assertTrue(violations.isEmpty(), explanation + ": " + violations);
    }

    @Test
    void controllersDoNotAccessPersistenceOrOwnBusinessTransactions() {
        rejectImports(Set.of("controller"),
                "(?:jakarta\\.persistence|org\\.springframework\\.(?:jdbc|transaction)|mghp\\.(?:repository|entity))\\.",
                "Controllers must use DTOs and services");
    }

    @Test
    void controllersDoNotDependOnOtherControllers() {
        var violations = new ArrayList<String>();
        for (var source : SOURCES) {
            if (!source.layer().equals("controller"))
                continue;
            String ownName = source.path().getFileName().toString().replace(".java", "");
            for (var dependency : source.tree().getImports()) {
                String name = dependency.getQualifiedIdentifier().toString();
                if (name.startsWith("pbl6.ctsv.mghp.") && name.matches(".*\\.[A-Z]\\w*Controller(?:\\..*)?"))
                    violations.add(ownName + ": " + name);
            }
            new TreeScanner<Void, Void>() {
                @Override
                public Void visitMemberSelect(MemberSelectTree node, Void unused) {
                    String owner = node.getExpression().toString();
                    if (owner.matches("(?:[\\w.]+\\.)?[A-Z]\\w*Controller") && !owner.equals(ownName)) {
                        violations.add(ownName + ": " + node);
                    }
                    return super.visitMemberSelect(node, unused);
                }
            }.scan(source.tree(), null);
        }
        assertTrue(violations.isEmpty(), "Controller-to-controller dependencies: " + violations);
    }

    @Test
    void servicesDoNotUseHttpOrPersistenceTools() {
        rejectImports(Set.of("service"),
                "(?:jakarta\\.(?:servlet|persistence)|org\\.springframework\\.(?:http|jdbc|web))\\.",
                "Services must be independent of HTTP and persistence tools");
        var violations = new ArrayList<String>();
        for (var source : SOURCES) {
            if (!source.layer().equals("service"))
                continue;
            new TreeScanner<Void, Void>() {
                @Override
                public Void visitMemberSelect(MemberSelectTree node, Void unused) {
                    if (Set.of("jdbc", "em").contains(node.getIdentifier().toString())) {
                        violations.add(source.path().getFileName() + ": " + node);
                    }
                    return super.visitMemberSelect(node, unused);
                }
            }.scan(source.tree(), null);
        }
        assertTrue(violations.isEmpty(), "Persistence tools exposed to services: " + violations);
    }

    @Test
    void sqlLivesOnlyInRepositories() {
        var violations = new ArrayList<String>();
        var sql = Pattern.compile(
                "(?is)(?:^\\s*(?:SELECT|INSERT|UPDATE|DELETE|DECLARE|WITH)\\s+.*|.*\\b(?:FROM|JOIN|UPDATE)\\s+dbo\\..*)");
        for (var source : SOURCES) {
            if (!Set.of("service", "controller", "dto", "mapper", "validator").contains(source.layer()))
                continue;
            new TreeScanner<Void, Void>() {
                @Override
                public Void visitLiteral(LiteralTree node, Void unused) {
                    if (node.getValue() instanceof String text && sql.matcher(text).matches()) {
                        violations
                            .add(source.path().getFileName() + ": " + text.substring(0, Math.min(60, text.length())));
                    }
                    return super.visitLiteral(node, unused);
                }
            }.scan(source.tree(), null);
        }
        assertTrue(violations.isEmpty(), "SQL outside repositories: " + violations);
    }

    @Test
    void repositoriesDoNotDependOnServicesOrControllers() {
        rejectImports(Set.of("repository"), "mghp\\.(?:service|controller)\\.",
                "Repositories must not call upper layers");
    }

    @Test
    void dtosDoNotReferenceEntitiesOrUpperLayers() {
        rejectImports(Set.of("dto"), "(?:mghp\\.(?:entity|service|repository|controller)|jakarta\\.persistence)\\.",
                "DTOs must not carry entities or depend on implementation layers");
    }

    @Test
    void mappersAndValidatorsDoNotAccessPersistenceOrServices() {
        rejectImports(Set.of("mapper", "validator"),
                "(?:mghp\\.(?:repository|service|controller)|jakarta\\.persistence|org\\.springframework\\.jdbc)\\.",
                "Mappers and validators must not query or orchestrate use cases");
    }

}

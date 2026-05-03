package com.example.migrationstudio.service;

import com.example.migrationstudio.model.BundleFile;
import com.example.migrationstudio.model.GitExportRequest;
import com.example.migrationstudio.model.GitExportResult;
import com.example.migrationstudio.model.MigrationBundle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

@Service
public class GitExportService {
  private final String configuredAllowedRoots;

  public GitExportService(@Value("${migration.git.allowed-roots:}") String configuredAllowedRoots) {
    this.configuredAllowedRoots = configuredAllowedRoots;
  }

  public GitExportResult exportBundle(MigrationBundle bundle, GitExportRequest request) {
    if (request.repositoryPath() == null || request.repositoryPath().isBlank()) {
      throw new IllegalArgumentException("Provide a repository path before using Git delivery.");
    }

    try {
      Path repoRoot = assertAllowedPath(Path.of(request.repositoryPath().trim()).toAbsolutePath().normalize());
      Files.createDirectories(repoRoot);

      boolean initialized = false;
      if (runGit(repoRoot, true, "rev-parse", "--is-inside-work-tree").exitCode() != 0) {
        if (!Boolean.TRUE.equals(request.initializeRepo())) {
          throw new IllegalArgumentException("The selected path is not a Git repository. Enable initialization or choose an existing repo.");
        }
        runGit(repoRoot, false, "init", "-b", "main");
        initialized = true;
      }

      runGit(repoRoot, false, "config", "user.name", System.getenv().getOrDefault("GIT_AUTHOR_NAME", "Migration Studio"));
      runGit(repoRoot, false, "config", "user.email", System.getenv().getOrDefault("GIT_AUTHOR_EMAIL", "migration-studio@example.com"));

      String targetBranch = request.branchName() == null || request.branchName().isBlank()
          ? "migration/" + bundle.rootDirectory()
          : request.branchName().trim();

      if (runGit(repoRoot, true, "rev-parse", "--verify", targetBranch).exitCode() == 0) {
        runGit(repoRoot, false, "checkout", targetBranch);
      } else {
        runGit(repoRoot, false, "checkout", "-b", targetBranch);
      }

      Path exportRoot = repoRoot.resolve("migration-output").resolve(bundle.rootDirectory());
      FileSystemUtils.deleteRecursively(exportRoot);
      writeBundle(exportRoot, bundle.files());

      runGit(repoRoot, false, "add", repoRoot.relativize(exportRoot).toString());
      if (runGit(repoRoot, true, "diff", "--cached", "--quiet").exitCode() == 0) {
        return new GitExportResult(
            repoRoot.toString(),
            targetBranch,
            "migration-output/" + bundle.rootDirectory(),
            initialized,
            false,
            null,
            null
        );
      }

      String commitMessage = request.commitMessage() == null || request.commitMessage().isBlank()
          ? "Add Temporal migration bundle for " + bundle.projectName()
          : request.commitMessage().trim();

      runGit(repoRoot, false, "commit", "-m", commitMessage);
      String sha = runGit(repoRoot, false, "rev-parse", "HEAD").stdout();

      return new GitExportResult(
          repoRoot.toString(),
          targetBranch,
          "migration-output/" + bundle.rootDirectory(),
          initialized,
          true,
          commitMessage,
          sha
      );
    } catch (IOException exception) {
      throw new IllegalStateException("Failed to export the migration bundle to Git.", exception);
    }
  }

  private void writeBundle(Path exportRoot, List<BundleFile> files) throws IOException {
    for (var file : files) {
      Path target = exportRoot.resolve(file.path()).normalize();
      Files.createDirectories(target.getParent());
      Files.writeString(target, file.content(), StandardCharsets.UTF_8);
    }
  }

  private Path assertAllowedPath(Path path) {
    var allowedRoots = allowedRoots();
    boolean allowed = allowedRoots.stream().anyMatch(root -> path.startsWith(root));
    if (!allowed) {
      throw new IllegalArgumentException("Git export path must be inside one of the allowed roots: " + allowedRoots);
    }
    return path;
  }

  private List<Path> allowedRoots() {
    if (configuredAllowedRoots != null && !configuredAllowedRoots.isBlank()) {
      return Stream.of(configuredAllowedRoots.split(java.io.File.pathSeparator))
          .map(String::trim)
          .filter(value -> !value.isBlank())
          .map(value -> Path.of(value).toAbsolutePath().normalize())
          .toList();
    }

    return List.of(
        Path.of("").toAbsolutePath().normalize(),
        Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize()
    );
  }

  private CommandResult runGit(Path workingDirectory, boolean allowFailure, String... args) {
    try {
      var command = new ArrayList<String>();
      command.add("git");
      command.addAll(List.of(args));
      var process = new ProcessBuilder(command)
          .directory(workingDirectory.toFile())
          .start();
      int exitCode = process.waitFor();
      String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
      String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8).trim();

      if (exitCode != 0 && !allowFailure) {
        throw new IllegalStateException(stderr.isBlank() ? stdout : stderr);
      }
      return new CommandResult(exitCode, stdout, stderr);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Git export was interrupted.", exception);
    } catch (IOException exception) {
      throw new IllegalStateException("Unable to execute git. Ensure git is installed in the runtime environment.", exception);
    }
  }

  private record CommandResult(int exitCode, String stdout, String stderr) {
  }
}

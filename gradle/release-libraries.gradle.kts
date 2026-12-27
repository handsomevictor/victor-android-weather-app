import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

/** Writes the names of all libraries in the release build. LibrariesTest compares them with the list on the about page. */
abstract class ListLibraries : DefaultTask() {
    /** The app itself. The libraries are what it depends on, directly or not. */
    @get:Input
    abstract val root: Property<ResolvedComponentResult>

    @get:OutputFile
    abstract val list: RegularFileProperty

    @TaskAction
    fun write() {
        val found = mutableSetOf<ResolvedComponentResult>()
        fun visit(component: ResolvedComponentResult) {
            if (found.add(component)) component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { visit(it.selected) }
        }
        visit(root.get())
        val names = found.mapNotNull { component -> (component.id as? ModuleComponentIdentifier)?.run { "$group:$module" } }
        list.get().asFile.writeText(names.distinct().sorted().joinToString("\n"))
    }
}

val listFile = layout.buildDirectory.file("reports/release-libraries.txt")
val listLibraries = tasks.register<ListLibraries>("listReleaseLibraries") {
    root = configurations.named("releaseRuntimeClasspath").flatMap { it.incoming.resolutionResult.rootComponent }
    list = listFile
}

tasks.withType<Test>().configureEach {
    inputs.files(listLibraries).withPathSensitivity(PathSensitivity.NONE)
    systemProperty("release.libraries", listFile.get().asFile.path)
}

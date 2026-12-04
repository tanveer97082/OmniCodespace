package com.omnicodespace.ide.data.build

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.error.YAMLException
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class WorkflowValidationResult(
    val file: File,
    val valid: Boolean,
    val message: String
)

@Singleton
class WorkflowValidationManager @Inject constructor() {

    fun validateWorkflows(workspaceRoot: File): List<WorkflowValidationResult> {
        val workflowsDirectory = File(workspaceRoot, ".github/workflows")
        val workflowFiles = workflowsDirectory.listFiles()
            ?.filter { it.isFile && (it.extension == "yml" || it.extension == "yaml") }
            ?.sortedBy { it.name }
            .orEmpty()

        val yaml = Yaml(SafeConstructor(LoaderOptions()))
        return workflowFiles.map { file ->
            try {
                val document = yaml.load<Any?>(file.readText())
                if (document is Map<*, *> && document.isNotEmpty()) {
                    WorkflowValidationResult(file, true, "Valid YAML workflow")
                } else {
                    WorkflowValidationResult(file, false, "Workflow must contain a non-empty YAML mapping")
                }
            } catch (error: YAMLException) {
                WorkflowValidationResult(file, false, error.localizedMessage ?: "Invalid YAML")
            } catch (error: IOException) {
                WorkflowValidationResult(file, false, error.localizedMessage ?: "Unable to read workflow")
            }
        }
    }
}

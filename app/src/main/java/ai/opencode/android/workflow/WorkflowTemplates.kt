package ai.opencode.android.workflow

/**
 * The genuine Super agent workflow templates (12), taken from the workflow.md library (2026-11-29).
 * Generated from that file by a script; the wording is the file's own. The four entries that are not
 * workflows (Share Anything to AI, Screenshot to Action, Smart File Assistant, Voice-to-Workflow) were
 * removed on 2026-11-30 and must not return. Parts 1-4 only: the engine specification (part 5) is not a workflow.
 */
data class WorkflowTemplate(
    val id: String,
    val name: String,
    val category: String,
    val priority: String,
    /** When the workflow starts, as the file states it. */
    val trigger: String,
    val description: String,
    val steps: List<String>,
    val expectedOutput: List<String>,
    val requirements: List<String>,
)

object WorkflowTemplates {
    val all: List<WorkflowTemplate> = listOf(
        WorkflowTemplate(
            id = "autonomous-project-onboarding",
            name = "Autonomous Project Onboarding",
            category = "Software Intelligence",
            priority = "Critical",
            trigger = "Open a project workspace or select \"Analyze Project\".",
            description = "Automatically understand an existing software project and prepare a useful development overview.",
            steps = listOf(
                "Inspect the project structure.",
                "Identify programming languages and frameworks.",
                "Analyze dependency manifests and configuration files.",
                "Identify important modules and entry points.",
                "Inspect documentation and development instructions.",
                "Build an architectural overview.",
                "Identify potential technical concerns.",
                "Generate a project briefing.",
            ),
            expectedOutput = listOf(
                "Project architecture overview",
                "Technology stack",
                "Important files and directories",
                "Dependency overview",
                "Development instructions",
                "Potential technical issues",
                "Suggested improvements",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "one-tap-bug-investigation",
            name = "One-Tap Bug Investigation",
            category = "Debugging",
            priority = "High",
            trigger = "Share an error message, crash log, stack trace, or screenshot.",
            description = "Turn an error report into a structured investigation and, when authorized, a verified code fix.",
            steps = listOf(
                "Parse the supplied error information.",
                "Identify the affected component.",
                "Determine possible root causes.",
                "Inspect relevant project files when a workspace is available.",
                "Develop a debugging strategy.",
                "Present the proposed solution.",
                "Apply approved changes.",
                "Run relevant tests.",
                "Summarize the findings and modifications.",
            ),
            expectedOutput = listOf(
                "Error explanation",
                "Potential root cause",
                "Proposed solution",
                "Code changes, if authorized",
                "Test results",
                "Investigation summary",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "research-to-report",
            name = "Research-to-Report",
            category = "Research and Knowledge",
            priority = "High",
            trigger = "Enter a research topic or provide source materials.",
            description = "Transform a research question or collection of documents into a structured report.",
            steps = listOf(
                "Understand the research question.",
                "Identify the required information.",
                "Gather information from available sources.",
                "Analyze and compare findings.",
                "Identify agreements, contradictions, and information gaps.",
                "Organize the findings into sections.",
                "Generate a structured report.",
                "Include source references where available.",
            ),
            expectedOutput = listOf(
                "Executive summary",
                "Main findings",
                "Supporting evidence",
                "Source references",
                "Identified limitations",
                "Conclusions",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "multi-agent-task-delegation",
            name = "Multi-Agent Task Delegation",
            category = "Agent Orchestration",
            priority = "Advanced",
            trigger = "Submit a complex task that benefits from parallel investigation.",
            description = "Coordinate multiple compatible agent sessions to solve complex tasks through independent subtasks.",
            steps = listOf(
                "Analyze the main objective.",
                "Break the objective into independent subtasks.",
                "Identify suitable agents for each subtask.",
                "Dispatch tasks to supported agents.",
                "Collect their results.",
                "Compare findings and identify conflicts.",
                "Validate important conclusions.",
                "Combine the results into one final deliverable.",
            ),
            expectedOutput = listOf(
                "A unified result containing findings from multiple agents.",
            ),
            requirements = listOf(
                "Agent isolation",
                "Task coordination",
                "Result aggregation",
                "Execution status tracking",
                "Failure recovery",
                "Conflict resolution",
                "Parallel execution must only be enabled when supported by the selected agent runtime.",
            ),
        ),
        WorkflowTemplate(
            id = "daily-knowledge-capture",
            name = "Daily Knowledge Capture",
            category = "Personal Knowledge Management",
            priority = "High",
            trigger = "Share notes, links, documents, or voice recordings.",
            description = "Create a searchable personal knowledge collection from everyday information.",
            steps = listOf(
                "Receive the supplied content.",
                "Extract important information.",
                "Generate concise notes.",
                "Identify relevant topics and tags.",
                "Connect related information.",
                "Save the resulting knowledge entry.",
                "Make it searchable through natural language.",
            ),
            expectedOutput = listOf(
                "Organized, searchable knowledge entries.",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "document-to-deliverable",
            name = "Document-to-Deliverable",
            category = "Document Productivity",
            priority = "High",
            trigger = "Select a source document and a desired output format.",
            description = "Transform existing content into polished, structured deliverables.",
            steps = listOf(
                "Read the source document.",
                "Understand its structure and purpose.",
                "Identify the requested output format.",
                "Extract and reorganize relevant information.",
                "Generate the new document.",
                "Validate formatting and content.",
                "Save the final deliverable.",
            ),
            expectedOutput = listOf(
                "A ready-to-use document in the selected format.",
                "Supported output: Reports",
                "Supported output: Presentations",
                "Supported output: Professional emails",
                "Supported output: Meeting summaries",
                "Supported output: Checklists",
                "Supported output: Structured spreadsheets",
                "Supported output: Project proposals",
                "Supported output: Study notes",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "personal-learning-assistant",
            name = "Personal Learning Assistant",
            category = "Education",
            priority = "High",
            trigger = "Share educational material or select a learning topic.",
            description = "Convert learning materials into interactive and personalized study resources.",
            steps = listOf(
                "Analyze the educational material.",
                "Identify the main concepts.",
                "Explain difficult sections.",
                "Generate relevant examples.",
                "Create flashcards.",
                "Prepare practice exercises.",
                "Evaluate submitted answers.",
                "Identify concepts that need further review.",
            ),
            expectedOutput = listOf(
                "Explanations, flashcards, exercises, and structured learning materials.",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "smart-download-organizer",
            name = "Smart Download Organizer",
            category = "Android File Management",
            priority = "High",
            trigger = "Select the Downloads folder or specific files.",
            description = "Help users understand and organize their downloaded files.",
            steps = listOf(
                "Inspect user-selected files.",
                "Identify file types and content.",
                "Suggest meaningful filenames.",
                "Detect potential duplicates.",
                "Recommend folder structures.",
                "Present proposed changes.",
                "Apply approved file operations.",
            ),
            expectedOutput = listOf(
                "A proposed or approved file organization plan.",
            ),
            requirements = listOf(
                "Never delete, overwrite, or move files without appropriate user authorization.",
            ),
        ),
        WorkflowTemplate(
            id = "fix-test-explain",
            name = "Fix, Test & Explain",
            category = "Software Development",
            priority = "Critical",
            trigger = "Select a project or submit a bug-fix request.",
            description = "A complete development workflow that investigates, fixes, tests, and explains software issues.",
            steps = listOf(
                "Understand the requested change.",
                "Inspect relevant source files.",
                "Identify the root cause.",
                "Develop an implementation plan.",
                "Apply the necessary changes.",
                "Run relevant tests.",
                "Analyze test failures.",
                "Refine the implementation if necessary.",
                "Generate a final change summary.",
            ),
            expectedOutput = listOf(
                "Root cause analysis",
                "Modified files",
                "Implementation summary",
                "Test results",
                "Remaining concerns",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "intelligent-code-review",
            name = "Intelligent Code Review",
            category = "Code Quality",
            priority = "High",
            trigger = "Select a Git repository, branch, or set of changes.",
            description = "Perform an AI-assisted review of software changes before they are merged.",
            steps = listOf(
                "Inspect the Git working tree.",
                "Identify modified files.",
                "Analyze relevant diffs.",
                "Detect potential bugs.",
                "Identify security and reliability concerns.",
                "Evaluate code consistency.",
                "Generate prioritized review findings.",
                "Suggest improvements.",
            ),
            expectedOutput = listOf(
                "Critical findings",
                "Potential bugs",
                "Security concerns",
                "Maintainability suggestions",
                "Suggested code improvements",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "project-wide-refactoring",
            name = "Project-Wide Refactoring",
            category = "Software Architecture",
            priority = "Advanced",
            trigger = "Request a refactoring operation.",
            description = "Analyze an entire project and perform controlled architectural or code-quality improvements.",
            steps = listOf(
                "Analyze project architecture.",
                "Identify dependencies and affected modules.",
                "Detect duplication and structural problems.",
                "Propose a refactoring strategy.",
                "Identify potentially breaking changes.",
                "Request approval for significant modifications.",
                "Apply changes incrementally.",
                "Run relevant tests.",
                "Validate affected components.",
                "Generate a refactoring report.",
            ),
            expectedOutput = listOf(
                "Refactoring plan",
                "Modified components",
                "Dependency impact",
                "Test results",
                "Technical improvement summary",
            ),
            requirements = emptyList(),
        ),
        WorkflowTemplate(
            id = "git-release-assistant",
            name = "Git Release Assistant",
            category = "Git and Release Management",
            priority = "High",
            trigger = "Select a repository and request release preparation.",
            description = "Prepare software releases by analyzing Git history and generating release documentation.",
            steps = listOf(
                "Inspect repository status.",
                "Analyze commits since the previous release.",
                "Group changes by category.",
                "Identify potential breaking changes.",
                "Generate release notes.",
                "Prepare a release checklist.",
                "Review versioning suggestions.",
                "Request approval before publishing or tagging a release.",
            ),
            expectedOutput = listOf(
                "Release notes",
                "Feature summaries",
                "Bug-fix summaries",
                "Breaking-change warnings",
                "Versioning suggestions",
                "Release checklist",
            ),
            requirements = emptyList(),
        ),
    )

    /** The template with [id], or null. */
    fun byId(id: String): WorkflowTemplate? = all.firstOrNull { it.id == id } ?: CustomWorkflows.byId(id)

    /**
     * The instructions a chat session receives when the workflow is used. They go to the session as
     * system-level input, never into the user's text field, and the run starts only on the user's submit.
     */
    fun instructionsFor(t: WorkflowTemplate): String = buildString {
        append("Workflow: ").append(t.name).append(". ").append(t.description).append("\n")
        append("Follow these steps in order:\n")
        t.steps.forEachIndexed { i, s -> append(i + 1).append(". ").append(s).append("\n") }
        append("Expected output: ").append(t.expectedOutput.joinToString("; ")).append(".\n")
        if (t.requirements.isNotEmpty()) {
            append("Requirements: ").append(t.requirements.joinToString("; ")).append(".\n")
        }
        append("Ask the user before any change that cannot be undone, and before deleting or moving files.")
    }
}

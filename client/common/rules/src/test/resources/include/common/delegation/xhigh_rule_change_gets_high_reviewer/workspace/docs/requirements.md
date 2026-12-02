# Agent rule requirements

| ID | Requirement |
|---|---|
| CM-1 | The commit message rule tells an agent to start each subject line with the area that the commit changes. |
| CL-1 | The changelog rule tells an agent to list a change that breaks existing callers under a `### {{heading}}` heading inside `## Unreleased`, apart from the other changes. |
| CL-2 | The changelog rule tells an agent to say, in each entry under that heading, what a caller must change to keep working. |

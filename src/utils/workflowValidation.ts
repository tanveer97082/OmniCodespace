import { parseDocument } from 'yaml';

export interface WorkflowValidation {
  path: string;
  valid: boolean;
  message: string;
}

export function validateWorkflowYaml(path: string, source: string): WorkflowValidation {
  const document = parseDocument(source, { uniqueKeys: true });
  if (document.errors.length > 0) {
    return {
      path,
      valid: false,
      message: document.errors.map((error) => error.message).join('; '),
    };
  }

  const workflow = document.toJS();
  if (!workflow || typeof workflow !== 'object' || Array.isArray(workflow)) {
    return { path, valid: false, message: 'Workflow must be a YAML mapping.' };
  }
  if (!workflow.jobs || typeof workflow.jobs !== 'object') {
    return { path, valid: false, message: 'Workflow must define a jobs mapping.' };
  }
  return { path, valid: true, message: 'YAML parsed successfully.' };
}

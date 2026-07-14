export async function uploadPolicyFile(file) {
  const formData = new FormData();
  formData.append('file', file);

  const response = await fetch('/api/v1/policies', {
    method: 'POST',
    body: formData,
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `Failed to upload policy: ${response.status}`);
  }

  return response.json();
}

export async function rewritePreview({
  file,
  processKey,
  name,
  userTaskId,
  policyId,
}) {
  const formData = new FormData();
  formData.append('file', file);
  formData.append('processKey', processKey);
  formData.append('name', name);
  formData.append('userTaskId', userTaskId);
  formData.append('policyId', policyId);

  const response = await fetch('/api/v1/processes/rewrite-preview', {
    method: 'POST',
    body: formData,
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `Failed to rewrite preview: ${response.status}`);
  }

  return response.json();
}

export async function uploadProcessFile({
  file,
  processKey,
  name,
  userTaskId,
  policyId,
}) {
  const formData = new FormData();
  formData.append('file', file);
  formData.append('processKey', processKey);
  formData.append('name', name);
  formData.append('userTaskId', userTaskId);
  formData.append('policyId', policyId);

  const response = await fetch('/api/v1/processes', {
    method: 'POST',
    body: formData,
  });

  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `Failed to save process: ${response.status}`);
  }

  return response.json();
}

export async function getProcess(processKey) {
  const response = await fetch(`/api/v1/processes/${encodeURIComponent(processKey)}`);

  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `Failed to fetch process: ${response.status}`);
  }

  return response.json();
}

export async function rewriteProcess(processKey) {
  const response = await fetch(
    `/api/v1/processes/${encodeURIComponent(processKey)}/rewrite`,
    {
      method: 'POST',
    }
  );

  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `Failed to rewrite process: ${response.status}`);
  }

  return response.json();
}

export async function getProcesses() {
  const response = await fetch('/api/v1/processes');

  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `Failed to fetch processes: ${response.status}`);
  }

  return response.json();
}

export async function uploadPolicyJson(policy) {
  if (!policy || typeof policy !== 'object') {
    throw new Error('Policy must be a JSON object');
  }

  const policyId =
      typeof policy.policyId === 'string' && policy.policyId.trim()
          ? policy.policyId.trim()
          : 'policy';

  const file = new File(
      [JSON.stringify(policy, null, 2)],
      `${policyId}.json`,
      {
        type: 'application/json',
      }
  );

  return uploadPolicyFile(file);
}
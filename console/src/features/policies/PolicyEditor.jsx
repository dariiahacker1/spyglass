import { useMemo, useRef, useState } from 'react';
import Ajv2020 from 'ajv/dist/2020.js';
import addFormats from 'ajv-formats';

import policySchema from './policy.schema.json';
import { createEmptyPolicy } from './createEmptyPolicy';
import { uploadPolicyJson } from '../../shared/api/rewriterApi';

const ajv = new Ajv2020({
    allErrors: true,
    strict: false,
});

addFormats(ajv);

const validatePolicy = ajv.compile(policySchema);

const SECTIONS = [
    { id: 'general', label: 'General' },
    { id: 'decision', label: 'Decision' },
    { id: 'context', label: 'Context' },
    { id: 'outputs', label: 'Outputs' },
    { id: 'guardrails', label: 'Guardrails' },
    { id: 'history', label: 'History' },
    { id: 'prompt', label: 'Prompt' },
];

function clone(value) {
    return structuredClone(value);
}

function setNestedValue(source, path, value) {
    const next = clone(source);
    let current = next;

    for (let index = 0; index < path.length - 1; index += 1) {
        const key = path[index];

        if (!current[key] || typeof current[key] !== 'object') {
            current[key] = {};
        }

        current = current[key];
    }

    current[path[path.length - 1]] = value;
    return next;
}

function StringListEditor({
                              values = [],
                              onChange,
                              placeholder,
                              addLabel = 'Add',
                          }) {
    const [draft, setDraft] = useState('');

    const addValue = () => {
        const value = draft.trim();

        if (!value || values.includes(value)) {
            return;
        }

        onChange([...values, value]);
        setDraft('');
    };

    const removeValue = (value) => {
        onChange(values.filter((item) => item !== value));
    };

    return (
        <div className="policy-list-editor">
            <div className="policy-inline-add">
                <input
                    type="text"
                    className="policy-input"
                    placeholder={placeholder}
                    value={draft}
                    onChange={(event) => setDraft(event.target.value)}
                    onKeyDown={(event) => {
                        if (event.key === 'Enter') {
                            event.preventDefault();
                            addValue();
                        }
                    }}
                />

                <button
                    type="button"
                    className="policy-small-button"
                    onClick={addValue}
                    disabled={!draft.trim()}
                >
                    {addLabel}
                </button>
            </div>

            {values.length > 0 ? (
                <div className="policy-chip-list">
                    {values.map((value) => (
                        <span className="policy-chip" key={value}>
          <span>{value}</span>

          <button
              type="button"
              className="policy-chip__remove"
              onClick={() => removeValue(value)}
              aria-label={`Remove ${value}`}
          >
            ×
          </button>
        </span>
                    ))}
                </div>
            ) : null}
        </div>
    );
}

function Toggle({ checked, onChange, label, description }) {
    return (
        <label className="policy-toggle-row">
      <span>
        <span className="policy-toggle-row__label">{label}</span>

          {description ? (
              <span className="policy-toggle-row__description">
            {description}
          </span>
          ) : null}
      </span>

            <span className="policy-toggle">
        <input
            type="checkbox"
            checked={Boolean(checked)}
            onChange={(event) => onChange(event.target.checked)}
        />

        <span className="policy-toggle__track">
          <span className="policy-toggle__thumb" />
        </span>
      </span>
        </label>
    );
}

function GeneralSection({ policy, change }) {
    return (
        <div className="policy-section-card">
            <div className="policy-section-heading">
                <h3>General</h3>
                <p>Identify the policy and the BPMN process where it can be used.</p>
            </div>

            <div className="policy-form-grid">
                <label className="policy-field">
                    <span className="policy-field__label">Policy ID</span>

                    <input
                        type="text"
                        className="policy-input policy-input--mono"
                        placeholder="loan_review_policy_v1"
                        value={policy.policyId || ''}
                        onChange={(event) =>
                            change(['policyId'], event.target.value)
                        }
                    />
                </label>

                <label className="policy-field">
                    <span className="policy-field__label">BPMN process ID</span>

                    <input
                        type="text"
                        className="policy-input policy-input--mono"
                        placeholder="loan_approval_demo"
                        value={policy.scope?.processId || ''}
                        onChange={(event) =>
                            change(['scope', 'processId'], event.target.value)
                        }
                    />
                </label>
            </div>
        </div>
    );
}

function DecisionSection({ policy, change }) {
    const threshold = policy.decision?.threshold?.base ?? 0.8;

    return (
        <div className="policy-section-card">
            <div className="policy-section-heading">
                <h3>Decision</h3>
                <p>Configure possible outcomes and automatic execution.</p>
            </div>

            <div className="policy-field">
                <span className="policy-field__label">Allowed outcomes</span>

                <StringListEditor
                    values={policy.decision?.allowedOutcomes || []}
                    placeholder="Approve"
                    addLabel="Add outcome"
                    onChange={(values) =>
                        change(['decision', 'allowedOutcomes'], values)
                    }
                />
            </div>

            <div className="policy-field">
                <div className="policy-field__header">
          <span className="policy-field__label">
            Confidence threshold
          </span>

                    <span className="policy-value-badge">
            {Number(threshold).toFixed(2)}
          </span>
                </div>

                <input
                    type="range"
                    className="policy-range"
                    min="0"
                    max="1"
                    step="0.01"
                    value={threshold}
                    onChange={(event) =>
                        change(
                            ['decision', 'threshold', 'base'],
                            Number(event.target.value)
                        )
                    }
                />

                <input
                    type="number"
                    className="policy-input policy-input--number"
                    min="0"
                    max="1"
                    step="0.01"
                    value={threshold}
                    onChange={(event) =>
                        change(
                            ['decision', 'threshold', 'base'],
                            Number(event.target.value)
                        )
                    }
                />
            </div>

            <Toggle
                label="Allow automatic execution"
                description="The decision may continue automatically when confidence and guardrails permit it."
                checked={policy.decision?.autoExecution}
                onChange={(value) =>
                    change(['decision', 'autoExecution'], value)
                }
            />
        </div>
    );
}

function ContextSection({ policy, setPolicy, change }) {
    const redactRules = policy.context?.redact || [];

    const addRedactRule = () => {
        change(
            ['context', 'redact'],
            [...redactRules, { var: '', strategy: 'mask' }]
        );
    };

    const updateRedactRule = (index, key, value) => {
        const nextRules = redactRules.map((rule, ruleIndex) =>
            ruleIndex === index
                ? {
                    ...rule,
                    [key]: value,
                }
                : rule
        );

        change(['context', 'redact'], nextRules);
    };

    const removeRedactRule = (index) => {
        setPolicy((current) => {
            const next = clone(current);

            next.context.redact = (next.context.redact || []).filter(
                (_, ruleIndex) => ruleIndex !== index
            );

            return next;
        });
    };

    return (
        <div className="policy-section-card">
            <div className="policy-section-heading">
                <h3>Context</h3>
                <p>Control which process variables can be sent to the AI.</p>
            </div>

            <div className="policy-field">
        <span className="policy-field__label">
          Process variables available to AI
        </span>

                <StringListEditor
                    values={policy.context?.variableWhitelist || []}
                    placeholder="loanAmount"
                    addLabel="Add variable"
                    onChange={(values) =>
                        change(['context', 'variableWhitelist'], values)
                    }
                />
            </div>

            <div className="policy-subsection">
                <div className="policy-subsection__header">
                    <div>
                        <h4>Sensitive-data handling</h4>
                        <p>Apply masking, hashing or removal before model invocation.</p>
                    </div>

                    <button
                        type="button"
                        className="policy-small-button"
                        onClick={addRedactRule}
                    >
                        Add rule
                    </button>
                </div>

                {redactRules.length ? (
                    <div className="policy-row-list">
                        {redactRules.map((rule, index) => (
                            <div
                                className="policy-row-card policy-redact-row"
                                key={`redact-${index}`}
                            >
                                <label className="policy-field">
                                    <span className="policy-field__label">Variable</span>

                                    <input
                                        type="text"
                                        className="policy-input policy-input--mono"
                                        placeholder="customerEmail"
                                        value={rule.var || ''}
                                        onChange={(event) =>
                                            updateRedactRule(
                                                index,
                                                'var',
                                                event.target.value
                                            )
                                        }
                                    />
                                </label>

                                <label className="policy-field">
                                    <span className="policy-field__label">Strategy</span>

                                    <select
                                        className="policy-input"
                                        value={rule.strategy || 'mask'}
                                        onChange={(event) =>
                                            updateRedactRule(
                                                index,
                                                'strategy',
                                                event.target.value
                                            )
                                        }
                                    >
                                        <option value="mask">Mask</option>
                                        <option value="hash">Hash</option>
                                        <option value="drop">Drop</option>
                                    </select>
                                </label>

                                <button
                                    type="button"
                                    className="policy-icon-button policy-icon-button--danger"
                                    onClick={() => removeRedactRule(index)}
                                    aria-label="Delete redaction rule"
                                >
                                    ×
                                </button>
                            </div>
                        ))}
                    </div>
                ) : (
                    <div className="policy-empty-box">
                        No sensitive-data rules configured.
                    </div>
                )}
            </div>
        </div>
    );
}

function OutputsSection({ policy, setPolicy, change }) {
    const keys = policy.patch?.keys || [];
    const requiredKeys = policy.patch?.requiredKeys || [];
    const outputSchema = policy.patch?.schema || [];

    const [newOutputName, setNewOutputName] = useState('');

    const addOutput = () => {
        const name = newOutputName.trim();

        if (!name || keys.includes(name)) {
            return;
        }

        setPolicy((current) => {
            const next = clone(current);

            next.patch.keys = [...(next.patch.keys || []), name];
            next.patch.schema = {
                ...(next.patch.schema || {}),
                [name]: {
                    type: 'string',
                },
            };

            return next;
        });

        setNewOutputName('');
    };

    const removeOutput = (name) => {
        setPolicy((current) => {
            const next = clone(current);

            next.patch.keys = (next.patch.keys || []).filter(
                (key) => key !== name
            );

            next.patch.requiredKeys = (
                next.patch.requiredKeys || []
            ).filter((key) => key !== name);

            delete next.patch.schema[name];

            return next;
        });
    };

    const updateOutputRules = (name, updater) => {
        setPolicy((current) => {
            const next = clone(current);

            const currentRules = next.patch.schema?.[name] || {
                type: 'string',
            };

            next.patch.schema[name] = updater(currentRules);

            return next;
        });
    };

    const toggleRequired = (name, required) => {
        const nextRequired = required
            ? [...new Set([...requiredKeys, name])]
            : requiredKeys.filter((key) => key !== name);

        change(['patch', 'requiredKeys'], nextRequired);
    };

    return (
        <div className="policy-section-card">
            <div className="policy-section-heading">
                <h3>Outputs</h3>
                <p>Define which values the model may return in the patch.</p>
            </div>

            <label className="policy-field">
        <span className="policy-field__label">
          Patch application mode
        </span>

                <select
                    className="policy-input"
                    value={policy.patch?.applyMode || 'onlyIfAutoTrue'}
                    onChange={(event) =>
                        change(['patch', 'applyMode'], event.target.value)
                    }
                >
                    <option value="onlyIfAutoTrue">
                        Apply only when automatic
                    </option>
                    <option value="always">Always apply</option>
                    <option value="never">Never apply</option>
                </select>
            </label>

            <div className="policy-inline-add">
                <input
                    type="text"
                    className="policy-input policy-input--mono"
                    placeholder="reviewComment"
                    value={newOutputName}
                    onChange={(event) => setNewOutputName(event.target.value)}
                    onKeyDown={(event) => {
                        if (event.key === 'Enter') {
                            event.preventDefault();
                            addOutput();
                        }
                    }}
                />

                <button
                    type="button"
                    className="policy-small-button"
                    onClick={addOutput}
                    disabled={!newOutputName.trim()}
                >
                    Add output
                </button>
            </div>

            {keys.length ? (
                <div className="policy-row-list">
                    {keys.map((name) => {
                        const rules = outputSchema[name] || {
                            type: 'string',
                        };

                        return (
                            <div className="policy-row-card" key={name}>
                                <div className="policy-output-header">
                                    <code>{name}</code>

                                    <div className="policy-output-header__right">
                                        <label className="policy-output-required">
                                            <span>Required</span>

                                            <span className="policy-toggle">
        <input
            type="checkbox"
            checked={requiredKeys.includes(name)}
            onChange={(event) =>
                toggleRequired(name, event.target.checked)
            }
        />

        <span className="policy-toggle__track">
          <span className="policy-toggle__thumb" />
        </span>
      </span>
                                        </label>

                                        <button
                                            type="button"
                                            className="policy-icon-button policy-icon-button--danger"
                                            onClick={() => removeOutput(name)}
                                            aria-label={`Delete ${name}`}
                                        >
                                            ×
                                        </button>
                                    </div>
                                </div>

                                <label className="policy-field policy-output-type-field">
                                    <span className="policy-field__label">Type</span>

                                    <select
                                        className="policy-input"
                                        value={rules.type || 'string'}
                                        onChange={(event) =>
                                            updateOutputRules(name, () => ({
                                                type: event.target.value,
                                            }))
                                        }
                                    >
                                        <option value="string">String</option>
                                        <option value="number">Number</option>
                                        <option value="boolean">Boolean</option>
                                    </select>
                                </label>

                                {rules.type === 'string' ? (
                                    <div className="policy-output-grid">
                                        <label className="policy-field">
                      <span className="policy-field__label">
                        Allowed values
                      </span>

                                            <input
                                                type="text"
                                                className="policy-input"
                                                placeholder="Approve, Decline"
                                                value={(rules.enum || []).join(', ')}
                                                onChange={(event) => {
                                                    const values = event.target.value
                                                        .split(',')
                                                        .map((value) => value.trim())
                                                        .filter(Boolean);

                                                    updateOutputRules(name, (current) => {
                                                        const next = {
                                                            ...current,
                                                        };

                                                        if (values.length) {
                                                            next.enum = values;
                                                        } else {
                                                            delete next.enum;
                                                        }

                                                        return next;
                                                    });
                                                }}
                                            />
                                        </label>

                                        <label className="policy-field">
                      <span className="policy-field__label">
                        Maximum length
                      </span>

                                            <input
                                                type="number"
                                                className="policy-input"
                                                min="1"
                                                placeholder="500"
                                                value={rules.maxLen ?? ''}
                                                onChange={(event) =>
                                                    updateOutputRules(name, (current) => {
                                                        const next = {
                                                            ...current,
                                                        };

                                                        if (event.target.value) {
                                                            next.maxLen = Number(
                                                                event.target.value
                                                            );
                                                        } else {
                                                            delete next.maxLen;
                                                        }

                                                        return next;
                                                    })
                                                }
                                            />
                                        </label>
                                    </div>
                                ) : null}

                                {rules.type === 'number' ? (
                                    <div className="policy-output-grid">
                                        <label className="policy-field">
                      <span className="policy-field__label">
                        Minimum
                      </span>

                                            <input
                                                type="number"
                                                className="policy-input"
                                                value={rules.min ?? ''}
                                                onChange={(event) =>
                                                    updateOutputRules(name, (current) => {
                                                        const next = {
                                                            ...current,
                                                        };

                                                        if (event.target.value !== '') {
                                                            next.min = Number(event.target.value);
                                                        } else {
                                                            delete next.min;
                                                        }

                                                        return next;
                                                    })
                                                }
                                            />
                                        </label>

                                        <label className="policy-field">
                      <span className="policy-field__label">
                        Maximum
                      </span>

                                            <input
                                                type="number"
                                                className="policy-input"
                                                value={rules.max ?? ''}
                                                onChange={(event) =>
                                                    updateOutputRules(name, (current) => {
                                                        const next = {
                                                            ...current,
                                                        };

                                                        if (event.target.value !== '') {
                                                            next.max = Number(event.target.value);
                                                        } else {
                                                            delete next.max;
                                                        }

                                                        return next;
                                                    })
                                                }
                                            />
                                        </label>
                                    </div>
                                ) : null}
                            </div>
                        );
                    })}
                </div>
            ) : (
                <div className="policy-empty-box">
                    No patch outputs configured.
                </div>
            )}
        </div>
    );
}

function formatConditionValue(value) {
    if (Array.isArray(value)) {
        return value.join(', ');
    }

    if (value === null || value === undefined) {
        return '';
    }

    return String(value);
}

function parseConditionValue(value, operator) {
    const trimmed = value.trim();

    if (operator === 'in') {
        return trimmed
            .split(',')
            .map((item) => item.trim())
            .filter(Boolean);
    }

    if (trimmed === 'true') return true;
    if (trimmed === 'false') return false;

    if (trimmed !== '' && !Number.isNaN(Number(trimmed))) {
        return Number(trimmed);
    }

    return trimmed;
}

function GuardrailsSection({ policy, change }) {
    const guardrails = policy.guardrails || [];

    const addGuardrail = () => {
        change(
            ['guardrails'],
            [
                ...guardrails,
                {
                    if: {
                        var: '',
                        op: 'eq',
                        value: '',
                    },
                    then: {
                        reason: '',
                    },
                },
            ]
        );
    };

    const updateGuardrail = (index, section, key, value) => {
        const next = guardrails.map((rule, ruleIndex) => {
            if (ruleIndex !== index) {
                return rule;
            }

            return {
                ...rule,
                [section]: {
                    ...(rule[section] || {}),
                    [key]: value,
                },
            };
        });

        change(['guardrails'], next);
    };

    const updateForceAuto = (index, value) => {
        const next = guardrails.map((rule, ruleIndex) => {
            if (ruleIndex !== index) {
                return rule;
            }

            const then = {
                ...(rule.then || {}),
            };

            if (value === '') {
                delete then.forceAuto;
            } else {
                then.forceAuto = value === 'true';
            }

            return {
                ...rule,
                then,
            };
        });

        change(['guardrails'], next);
    };

    const removeGuardrail = (index) => {
        change(
            ['guardrails'],
            guardrails.filter((_, ruleIndex) => ruleIndex !== index)
        );
    };

    return (
        <div className="policy-section-card">
            <div className="policy-section-heading policy-section-heading--with-action">
                <div>
                    <h3>Guardrails</h3>
                    <p>Apply deterministic rules after the model response.</p>
                </div>

                <button
                    type="button"
                    className="policy-small-button"
                    onClick={addGuardrail}
                >
                    Add guardrail
                </button>
            </div>

            {guardrails.length ? (
                <div className="policy-row-list">
                    {guardrails.map((rule, index) => (
                        <div
                            className="policy-row-card"
                            key={`guardrail-${index}`}
                        >
                            <div className="policy-output-header">
                                <strong>Rule {index + 1}</strong>

                                <button
                                    type="button"
                                    className="policy-icon-button policy-icon-button--danger"
                                    onClick={() => removeGuardrail(index)}
                                    aria-label={`Delete rule ${index + 1}`}
                                >
                                    ×
                                </button>
                            </div>

                            <div className="policy-rule-label">IF</div>

                            <div className="policy-guardrail-grid">
                                <label className="policy-field">
                                    <span className="policy-field__label">Variable</span>

                                    <input
                                        type="text"
                                        className="policy-input policy-input--mono"
                                        value={rule.if?.var || ''}
                                        placeholder="age"
                                        onChange={(event) =>
                                            updateGuardrail(
                                                index,
                                                'if',
                                                'var',
                                                event.target.value
                                            )
                                        }
                                    />
                                </label>

                                <label className="policy-field">
                                    <span className="policy-field__label">Operator</span>

                                    <select
                                        className="policy-input"
                                        value={rule.if?.op || 'eq'}
                                        onChange={(event) =>
                                            updateGuardrail(
                                                index,
                                                'if',
                                                'op',
                                                event.target.value
                                            )
                                        }
                                    >
                                        <option value="eq">Equals</option>
                                        <option value="neq">Does not equal</option>
                                        <option value="gt">Greater than</option>
                                        <option value="lt">Less than</option>
                                        <option value="in">Is one of</option>
                                    </select>
                                </label>

                                <label className="policy-field">
                                    <span className="policy-field__label">Value</span>

                                    <input
                                        type="text"
                                        className="policy-input"
                                        placeholder={
                                            rule.if?.op === 'in'
                                                ? 'A, B, C'
                                                : '18'
                                        }
                                        value={formatConditionValue(rule.if?.value)}
                                        onChange={(event) =>
                                            updateGuardrail(
                                                index,
                                                'if',
                                                'value',
                                                parseConditionValue(
                                                    event.target.value,
                                                    rule.if?.op
                                                )
                                            )
                                        }
                                    />
                                </label>
                            </div>

                            <div className="policy-rule-label">THEN</div>

                            <div className="policy-guardrail-grid">
                                <label className="policy-field">
                  <span className="policy-field__label">
                    Force automatic execution
                  </span>

                                    <select
                                        className="policy-input"
                                        value={
                                            typeof rule.then?.forceAuto === 'boolean'
                                                ? String(rule.then.forceAuto)
                                                : ''
                                        }
                                        onChange={(event) =>
                                            updateForceAuto(index, event.target.value)
                                        }
                                    >
                                        <option value="">Do not override</option>
                                        <option value="true">Force automatic</option>
                                        <option value="false">Force manual</option>
                                    </select>
                                </label>

                                <label className="policy-field">
                  <span className="policy-field__label">
                    Force outcome
                  </span>

                                    <input
                                        type="text"
                                        className="policy-input"
                                        placeholder="Decline"
                                        value={rule.then?.forceOutcome || ''}
                                        onChange={(event) =>
                                            updateGuardrail(
                                                index,
                                                'then',
                                                'forceOutcome',
                                                event.target.value
                                            )
                                        }
                                    />
                                </label>

                                <label className="policy-field">
                                    <span className="policy-field__label">Reason</span>

                                    <input
                                        type="text"
                                        className="policy-input"
                                        placeholder="Applicant is under 18"
                                        value={rule.then?.reason || ''}
                                        onChange={(event) =>
                                            updateGuardrail(
                                                index,
                                                'then',
                                                'reason',
                                                event.target.value
                                            )
                                        }
                                    />
                                </label>
                            </div>
                        </div>
                    ))}
                </div>
            ) : (
                <div className="policy-empty-box">
                    No deterministic guardrails configured.
                </div>
            )}
        </div>
    );
}

function HistorySection({ policy, change }) {
    const history = policy.history || {};

    return (
        <div className="policy-section-card">
            <div className="policy-section-heading">
                <h3>History</h3>
                <p>Configure storage and retrieval of similar decision cases.</p>
            </div>

            <div className="policy-toggle-list">
                <Toggle
                    label="Enable history"
                    checked={history.enabled}
                    onChange={(value) =>
                        change(['history', 'enabled'], value)
                    }
                />

                <Toggle
                    label="Store decision episodes"
                    checked={history.write}
                    onChange={(value) =>
                        change(['history', 'write'], value)
                    }
                />

                <Toggle
                    label="Retrieve similar cases"
                    checked={history.retrieve}
                    onChange={(value) =>
                        change(['history', 'retrieve'], value)
                    }
                />
            </div>

            <div className="policy-form-grid">
                <label className="policy-field">
          <span className="policy-field__label">
            Retrieved cases
          </span>

                    <input
                        type="number"
                        className="policy-input"
                        min="1"
                        value={history.topK ?? 5}
                        onChange={(event) =>
                            change(
                                ['history', 'topK'],
                                Number(event.target.value)
                            )
                        }
                    />
                </label>

                <label className="policy-field">
          <span className="policy-field__label">
            Cases included in prompt
          </span>

                    <input
                        type="number"
                        className="policy-input"
                        min="1"
                        value={history.maxPromptCases ?? 3}
                        onChange={(event) =>
                            change(
                                ['history', 'maxPromptCases'],
                                Number(event.target.value)
                            )
                        }
                    />
                </label>
            </div>

            <div className="policy-field">
        <span className="policy-field__label">
          Stored context variables
        </span>

                <StringListEditor
                    values={history.storeContextFields || []}
                    placeholder="loanAmount"
                    addLabel="Add variable"
                    onChange={(values) =>
                        change(['history', 'storeContextFields'], values)
                    }
                />
            </div>

            <div className="policy-field">
        <span className="policy-field__label">
          Variables used for similarity search
        </span>

                <StringListEditor
                    values={history.indexContextFields || []}
                    placeholder="creditScore"
                    addLabel="Add variable"
                    onChange={(values) =>
                        change(['history', 'indexContextFields'], values)
                    }
                />
            </div>
        </div>
    );
}

function PromptSection({ policy, change }) {
    return (
        <div className="policy-section-card">
            <div className="policy-section-heading">
                <h3>Prompt</h3>
                <p>Provide the task definition and additional instructions.</p>
            </div>

            <label className="policy-field">
                <span className="policy-field__label">System prompt</span>

                <textarea
                    className="policy-input policy-textarea"
                    placeholder="You are evaluating a loan application..."
                    value={policy.prompt?.system || ''}
                    onChange={(event) =>
                        change(['prompt', 'system'], event.target.value)
                    }
                />
            </label>

            <div className="policy-field">
        <span className="policy-field__label">
          Additional instructions
        </span>

                <StringListEditor
                    values={policy.prompt?.instructions || []}
                    placeholder="Prefer manual review for borderline cases"
                    addLabel="Add instruction"
                    onChange={(values) =>
                        change(['prompt', 'instructions'], values)
                    }
                />
            </div>
        </div>
    );
}

export default function PolicyEditor() {
    const fileInputRef = useRef(null);

    const [policy, setPolicy] = useState(() => createEmptyPolicy());
    const [activeSection, setActiveSection] = useState('general');
    const [status, setStatus] = useState('idle');
    const [message, setMessage] = useState(null);
    const [showValidation, setShowValidation] = useState(false);
    const [importedFileName, setImportedFileName] = useState('');

    const validation = useMemo(() => {
        const valid = validatePolicy(policy);

        return {
            valid,
            errors: valid ? [] : validatePolicy.errors || [],
        };
    }, [policy]);

    const formattedJson = useMemo(
        () => JSON.stringify(policy, null, 2),
        [policy]
    );

    const change = (path, value) => {
        setPolicy((current) => setNestedValue(current, path, value));
        setMessage(null);
        setShowValidation(false);
    };

    const handleNew = () => {
        setPolicy(createEmptyPolicy());
        setActiveSection('general');
        setMessage(null);
        setShowValidation(false);
        setImportedFileName('');
    };

    const handleImport = async (event) => {
        const file = event.target.files?.[0];
        event.target.value = '';

        if (!file) return;

        try {
            const parsed = JSON.parse(await file.text());

            if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
                throw new Error('Policy JSON must contain an object.');
            }

            setPolicy(parsed);
            setActiveSection('general');
            setShowValidation(false);
            setImportedFileName(file.name);
            setMessage(null);
        } catch (error) {
            console.error(error);

            setMessage({
                type: 'error',
                text: error.message || 'Failed to load policy JSON.',
            });
        }
    };

    const handleDownload = () => {
        const fileName = policy.policyId?.trim() || 'policy';

        const url = URL.createObjectURL(
            new Blob([formattedJson], {
                type: 'application/json;charset=utf-8',
            })
        );

        const link = document.createElement('a');
        link.href = url;
        link.download = `${fileName}.json`;

        document.body.appendChild(link);
        link.click();
        link.remove();

        URL.revokeObjectURL(url);
    };

    const handleSave = async () => {
        if (!validation.valid) {
            setShowValidation(true);
            setMessage(null);
            return;
        }

        setShowValidation(false);

        try {
            setStatus('saving');
            setMessage(null);

            const saved = await uploadPolicyJson(policy);

            setMessage({
                type: 'success',
                text: `Policy ${
                    saved.policyId || policy.policyId
                } saved successfully.`,
            });
        } catch (error) {
            console.error(error);

            setMessage({
                type: 'error',
                text: error.message || 'Failed to save policy.',
            });
        } finally {
            setStatus('idle');
        }
    };

    const renderSection = () => {
        switch (activeSection) {
            case 'general':
                return <GeneralSection policy={policy} change={change} />;

            case 'decision':
                return <DecisionSection policy={policy} change={change} />;

            case 'context':
                return (
                    <ContextSection
                        policy={policy}
                        setPolicy={setPolicy}
                        change={change}
                    />
                );

            case 'outputs':
                return (
                    <OutputsSection
                        policy={policy}
                        setPolicy={setPolicy}
                        change={change}
                    />
                );

            case 'guardrails':
                return (
                    <GuardrailsSection
                        policy={policy}
                        change={change}
                    />
                );

            case 'history':
                return <HistorySection policy={policy} change={change} />;

            case 'prompt':
                return <PromptSection policy={policy} change={change} />;

            default:
                return null;
        }
    };

    return (
        <section className="policy-editor-grid">
            <div className="panel policy-editor-panel">
                <div className="policy-editor-header">
                    <div>
                        <p className="panel__eyebrow">Policy configuration</p>
                        <h2 className="panel__title">Create or edit policy</h2>
                    </div>

                    <div className="policy-editor-header__right">
                        <div className="policy-editor-actions">
                            <button
                                type="button"
                                className="policy-action-button"
                                onClick={handleNew}
                                disabled={status !== 'idle'}
                            >
                                New
                            </button>

                            <button
                                type="button"
                                className="policy-action-button"
                                onClick={() => fileInputRef.current?.click()}
                                disabled={status !== 'idle'}
                            >
                                Upload JSON
                            </button>

                            <input
                                ref={fileInputRef}
                                type="file"
                                accept=".json,application/json"
                                hidden
                                onChange={handleImport}
                            />

                            <button
                                type="button"
                                className="policy-action-button"
                                onClick={handleDownload}
                                disabled={status !== 'idle'}
                            >
                                Download
                            </button>
                        </div>

                        {importedFileName ? (
                            <div className="policy-import-status">
                                <span className="policy-import-status__icon">✓</span>
                                <span>{importedFileName}</span>
                            </div>
                        ) : null}
                    </div>
                </div>

                <nav className="policy-tabs" aria-label="Policy sections">
                    {SECTIONS.map((section) => (
                        <button
                            key={section.id}
                            type="button"
                            className={[
                                'policy-tab',
                                activeSection === section.id
                                    ? 'policy-tab--active'
                                    : '',
                            ].join(' ')}
                            onClick={() => setActiveSection(section.id)}
                        >
                            {section.label}
                        </button>
                    ))}
                </nav>

                <div className="policy-section-content">
                    {renderSection()}
                </div>

                {showValidation && !validation.valid ? (
                    <details className="policy-save-warning">
                        <summary>
                            {validation.errors.length === 1
                                ? '1 validation error'
                                : `${validation.errors.length} validation errors`}
                        </summary>

                        <ul className="policy-save-warning__list">
                            {validation.errors.slice(0, 10).map((error, index) => (
                                <li key={`${error.instancePath}-${index}`}>
                                    {error.instancePath || '/'}: {error.message}
                                </li>
                            ))}
                        </ul>
                    </details>
                ) : null}

                {message ? (
                    <div
                        className={`message ${
                            message.type === 'success'
                                ? 'message--success'
                                : 'message--error'
                        }`}
                    >
                        {message.text}
                    </div>
                ) : null}

                <button
                    type="button"
                    className="primary-button primary-button--policy-save"
                    onClick={handleSave}
                    disabled={status !== 'idle'}
                >
                    {status === 'saving' ? 'Saving...' : 'Save policy'}
                </button>
            </div>

            <aside className="panel policy-preview-panel">
                <div className="panel__header">
                    <p className="panel__eyebrow">Preview</p>
                    <h2 className="panel__title">Policy JSON</h2>
                </div>

                <pre className="policy-json-preview">
          <code>{formattedJson}</code>
        </pre>
            </aside>
        </section>
    );
}
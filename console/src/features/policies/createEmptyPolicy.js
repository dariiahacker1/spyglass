export function createEmptyPolicy() {
    return {
        policyId: '',
        scope: {
            processId: '',
        },
        decision: {
            allowedOutcomes: [],
            threshold: {
                base: 0.8,
            },
            autoExecution: true,
        },
        context: {
            variableWhitelist: [],
            redact: [],
        },
        patch: {
            keys: [],
            requiredKeys: [],
            schema: {},
            applyMode: 'onlyIfAutoTrue',
        },
        guardrails: [],
        history: {
            enabled: false,
            write: false,
            retrieve: false,
            topK: 5,
            storeContextFields: [],
            indexContextFields: [],
            maxPromptCases: 3,
        },
        prompt: {
            system: '',
            instructions: [],
        },
    };
}
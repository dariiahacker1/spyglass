import os
from typing import Dict, Type

from .llm_providers import (
    BaseLLMProvider,
    OllamaProvider,
    OpenAICompatibleProvider,
    OpenAIProvider,
)

_PROVIDER_REGISTRY: Dict[str, Type[BaseLLMProvider]] = {
    "openai": OpenAIProvider,
    "openai-compatible": OpenAICompatibleProvider,
    "ollama": OllamaProvider,
}


class LLMClient:
    @staticmethod
    def register_provider(name: str, provider_cls: Type[BaseLLMProvider]) -> None:
        if not name or not name.strip():
            raise RuntimeError("Provider name must not be empty")

        if not issubclass(provider_cls, BaseLLMProvider):
            raise RuntimeError("Custom provider must inherit from BaseLLMProvider")

        _PROVIDER_REGISTRY[name.strip().lower()] = provider_cls

    @staticmethod
    def _build_provider() -> BaseLLMProvider:
        provider_name = os.getenv("LLM_PROVIDER", "openai").strip().lower()
        provider_cls = _PROVIDER_REGISTRY.get(provider_name)

        if provider_cls is None:
            raise RuntimeError(
                f"Unsupported LLM_PROVIDER='{provider_name}'. Supported: {sorted(_PROVIDER_REGISTRY.keys())}"
            )

        return provider_cls()

    @staticmethod
    def call_llm(policy: dict, system_prompt: str, user_prompt: str):
        provider = LLMClient._build_provider()
        return provider.generate(policy, system_prompt, user_prompt)


def register_provider(name: str, provider_cls: Type[BaseLLMProvider]) -> None:
    LLMClient.register_provider(name, provider_cls)


def call_llm(policy: dict, system_prompt: str, user_prompt: str):
    return LLMClient.call_llm(policy, system_prompt, user_prompt)
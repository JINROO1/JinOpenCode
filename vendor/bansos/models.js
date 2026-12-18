export const OPENCODE_MODELS = [
  { id: "big-pickle", name: "Big Pickle", contextWindow: 200000, maxTokens: 32000, reasoning: true },
  { id: "deepseek-v4.1-flash-free", name: "DeepSeek V4.1 Flash Free", contextWindow: 200000, maxTokens: 32000, reasoning: true, vision: true },
  { id: "flint-v1.1-free", name: "Flint 1.1 Free", contextWindow: 262144, maxTokens: 262144, reasoning: true },
  { id: "hy4-flash-free", name: "Hy4 Flash Free", contextWindow: 1048576, maxTokens: 65536, reasoning: true, vision: true },
  { id: "iceman-free", name: "Iceman Free", contextWindow: 262144, maxTokens: 131072, reasoning: true },
  { id: "mimo-v2.6-flash-free", name: "MiMo V2.6 Flash Free", contextWindow: 200000, maxTokens: 32000, reasoning: true, vision: true },
  { id: "muse-ember-1.1-free", name: "Muse Ember 1.1 Free", contextWindow: 1048576, maxTokens: 270000, reasoning: true, vision: true },
  { id: "nemotron-3.5-lightning-free", name: "Nemotron 3.5 Lightning Free", contextWindow: 262144, maxTokens: 262144, reasoning: true },
  { id: "nemotron-3.5-super-vl-free", name: "Nemotron 3.5 Super VL Free", contextWindow: 1048576, maxTokens: 131072, reasoning: true, vision: true },
  { id: "seaglass-alpha-free", name: "Seaglass Alpha Free", contextWindow: 1048576, maxTokens: 131072, reasoning: true },
  { id: "subq-savant-1.4-free", name: "SubQ Savant 1.4 Free", contextWindow: 4194304, maxTokens: 4194304, reasoning: true, vision: true }
];

export const KILO_MODELS = [
  { id: "kilo-auto/free", name: "Kilo Auto Free", contextWindow: 256000, maxTokens: 32768, reasoning: false },
  { id: "meta/muse-ember-1.1:free", name: "Muse Ember 1.1 Free", contextWindow: 1048576, maxTokens: 524288, reasoning: true, vision: true },
  { id: "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free", name: "Nemotron 3 Nano Omni Free", contextWindow: 256000, maxTokens: 65536, reasoning: true, vision: true },
  { id: "nvidia/nemotron-3-ultra-550b-a55b:free", name: "Nemotron 3 Ultra Free", contextWindow: 1048576, maxTokens: 65536, reasoning: true },
  { id: "nvidia/nemotron-3.5-lightning:free", name: "Nemotron 3.5 Lightning Free", contextWindow: 1048576, maxTokens: 65536, reasoning: true },
  { id: "nvidia/nemotron-3.5-super-vl:free", name: "Nemotron 3.5 Super VL Free", contextWindow: 1048576, maxTokens: 131072, reasoning: true, vision: true },
  { id: "openrouter/free", name: "OpenRouter Free (auto)", contextWindow: 200000, maxTokens: 65536, reasoning: false, vision: true },
  { id: "recursive/flint-v1.1:free", name: "Flint 1.1 Free (Kilo)", contextWindow: 262144, maxTokens: 235000, reasoning: true },
  { id: "reflection/beam-contributor", name: "Beam 1.0 Contributor", contextWindow: 1048576, maxTokens: 131072, reasoning: true },
  { id: "stealth/glyph-cluster", name: "Glyph Cluster", contextWindow: 256000, maxTokens: 256000, reasoning: true },
  { id: "liquid/lfm-3-1.7b:free", name: "LFM 3 1.7B Free", contextWindow: 262144, maxTokens: 8192, reasoning: true }
];

export const KILO_MODEL_IDS = new Set(KILO_MODELS.map(m => m.id));
export const OPENCODE_MODEL_IDS = new Set(OPENCODE_MODELS.map(m => m.id));
export const ALL_BANSOS_MODELS = [...OPENCODE_MODELS, ...KILO_MODELS];

export function isKiloModel(modelId) {
  return KILO_MODEL_IDS.has(modelId);
}

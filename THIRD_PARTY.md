# Third-party components

DubTxt's own code is licensed under [Apache-2.0](LICENSE). It uses these components under their own terms.

## In the app

| Component | Used for | Licence |
|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 | Speech recognition | Apache-2.0 |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | Used by sherpa-onnx | MIT |
| [Silero VAD](https://github.com/snakers4/silero-vad) | Detecting speech (also in this repository) | MIT |
| [CTranslate2](https://github.com/OpenNMT/CTranslate2) 4.9.5 | Running quickmt | MIT |
| [SentencePiece](https://github.com/google/sentencepiece) 0.2.1 | Splitting text for quickmt | Apache-2.0 |
| [voxnexus-mt.cpp](https://github.com/VoxNexusAI/voxnexus-mt.cpp) 0.1.3, based on [llama.cpp](https://github.com/ggml-org/llama.cpp) | Running VoxNexus, Hy-MT and LFM2 | MIT |
| [OkHttp](https://github.com/square/okhttp) 4.12 | Connecting to Gemini Live | Apache-2.0 |
| [ML Kit Translation](https://developers.google.com/ml-kit/language/translation) | Translation | [ML Kit terms](https://developers.google.com/ml-kit/terms) (not open source) |

## Models the user can download

None of these are included in the app or this repository.

| Model | By | Licence |
|---|---|---|
| [SenseVoice Small](https://github.com/FunAudioLLM/SenseVoice) | FunAudioLLM, Alibaba Group | [FunASR Model License](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE) |
| [Nemotron 3.5 ASR](https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b) | NVIDIA | [OpenMDW 1.1](https://openmdw.ai/license/1-1/) |
| [CAM++ speaker model](https://github.com/modelscope/3D-Speaker) | 3D-Speaker | Apache-2.0 |
| [quickmt](https://huggingface.co/quickmt) ko-en, ja-en, zh-en | quickmt | CC BY 4.0 |
| [Hy-MT3 and Hy-MT2 1.8B](https://huggingface.co/tencent) | Tencent | Apache-2.0 |
| [LFM2-350M-ENJP-MT](https://huggingface.co/LiquidAI/LFM2-350M-ENJP-MT) | Liquid AI | LFM Open License 1.0. Commercial use is limited by revenue |
| [VoxNexus-MT 0.6B](https://huggingface.co/voxnexusai/VoxNexus-MT-0.6B-GGUF) | CYBERNEXUS TECHNOLOGY | VoxNexus MT Community License 1.0 and [Gemma terms](https://gemma.ai/resources/terms). Users accept it and import the file themselves |

[Gemini Live](https://ai.google.dev/gemini-api/terms) is an online service by Google, used with the user's own key.

The screenshots and accuracy tests use recordings from [FLEURS](https://huggingface.co/datasets/google/fleurs) by Google (CC BY 4.0). No recordings are included here.

## Silero VAD licence

MIT License. Copyright (c) 2020-present Silero Team

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

# Third-party components

DubTxt's own code is licensed under [Apache-2.0](LICENSE). It uses these components under their own terms.

| Component | Used for | Licence | How you get it |
|---|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 | Running the speech model | Apache-2.0 | In the APK |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | Used by sherpa-onnx | MIT | In the APK |
| [Silero VAD](https://github.com/snakers4/silero-vad) | Detecting speech | MIT | In this repository and the APK |
| [ML Kit Translation](https://developers.google.com/ml-kit/language/translation) | Translation | [ML Kit terms](https://developers.google.com/ml-kit/terms) (not open source) | Library in the APK; language models downloaded by the user |
| [SenseVoice Small](https://github.com/FunAudioLLM/SenseVoice) by FunAudioLLM, Alibaba Group | Speech recognition | [FunASR Model License](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE) | [Converted model](https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17) downloaded by the user |

The screenshots and accuracy tests use recordings from [FLEURS](https://huggingface.co/datasets/google/fleurs) by Google (CC BY 4.0). No recordings are included here.

## Silero VAD licence

MIT License. Copyright (c) 2020-present Silero Team

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

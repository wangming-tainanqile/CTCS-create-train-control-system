# CTCS 列车控制 Mod — 致谢与许可说明

本项目本体使用 **GNU Affero General Public License v3.0 only**（SPDX: `AGPL-3.0-only`，
OSI 认可；全文见仓库根目录 `LICENSE`）。允许自由使用、修改与再分发（含商用），衍生作品
必须以同一许可证开源；若修改后的版本通过网络与用户交互，AGPL 第 13 条要求向用户提供
对应源代码。本文件列出的是第三方参考项目及其各自的许可证。

Copyright (C) 2026 CTCS Train Control contributors.

本 Mod 在开发过程中参考了下列开源项目。我们只参考其公开 API 语义与算法思路，
没有复制其源码；若未来复用其代码，将按对应许可证履行相应义务。

## 1. Create: Dynamic Blocking (Create_ATP)
- 来源：https://github.com/wess09/Create_ATP
- 作者：wess09
- 参考内容：沿轨道图扫描前方列车、动态闭塞与制动距离思路。
- 说明：该仓库未提供 LICENSE 文件，本项目为独立实现。

## 2. Create Railways Navigator (CRN)
- 来源：https://github.com/MisterJulsen/Create-Train-Navigator
- 作者：MisterJulsen
- 许可证：LGPL-3.0（https://www.gnu.org/licenses/lgpl-3.0.txt）
- 参考内容：确认 Create 中 `navigation.destination` 表示当前行程条目指向的车站
  （即“下一站”），`navigation.distanceToDestination` 是到该站的轨道剩余距离；
  无行程时二者不可用。
- 说明：本项目未复制 CRN 的任何源码。

## 3. Create Realism
- 来源：https://github.com/stacode123/CreateRealism
- 作者：Stacode / Stanisław łajszczak
- 许可证：MIT
- 参考内容：制动曲线 `v = sqrt(2·a·d·k)`、安全系数与制动距离分级的设计思路。
  本项目中的 ATP 实现为独立编写，参数与结构均不同。
- 以下为其 MIT 许可原文，按许可要求保留：

```
MIT License

Copyright (c) 2025 Stanisław łajszczak

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## 4. Create Mod
- 来源：https://github.com/Creators-of-Create/Create
- 说明：本项目通过其公开 API 交互，未捆绑 Create 的代码或资源。

## 5. CreateTrainControl（VVVF / 牵引电机音效）
- 来源：https://github.com/AndreaFrederica/CreateTrainControl
- 作者：AndreaFrederica
- 许可证：MIT（许可原文见 `licenses/CreateTrainControl-MIT.txt`）
- 参考/使用内容：8 段 VVVF 逆变音 + 2 段电机音的音效文件，以及按速度分层切换音轨、变频调调的实现思路。
  `VvvfPlayback` 为本项目改写，播放实例与清理逻辑独立实现。
- 上游说明：最初的 VVVF 音频与实现 Demo 由「和光 Channel」提供。
- 第三方：上游自带的 Wenting Zhang 音效许可见
  `licenses/CreateTrainControl-ThirdParty-WentingZhang-MIT.txt`。
- 两份 MIT 许可原文按许可要求随本仓库分发。

---

除上述明确标注的音效外，CTCS 本体的贴图、界面与逻辑代码为本项目原创生成。

#pragma once
// 超级机枪射手序列帧动画：独立于 reanim，用 compiled/supergatling/<FORM>/<ACT>/frame_NNN.png
#include "graphics/Image.h"
#include <unordered_map>
#include <string>
#include <cstdio>

namespace Sexy { class Graphics; class SexyAppBase; }

class SuperGatlingAnim
{
public:
    enum Act : int { IDLE = 0, ATTACK = 1, ULT = 2 };

    static SuperGatlingAnim& Instance();

    // 取某形态某动作的帧数（来自清单）
    int FrameCount(int form, int act) const;

    // 画一帧：x,y 是植物逻辑坐标；form/act/frame 从0开始
    // 返回是否成功（图片是否存在）
    bool DrawFrame(Sexy::SexyAppBase* app, Sexy::Graphics* g,
                   int form, int act, int frame, float x, float y);

    // 清理缓存（关卡结束/切场景时可选调用）
    void Clear();

private:
    SuperGatlingAnim() = default;
    Sexy::Image* Get(Sexy::SexyAppBase* app, int form, int act, int frame);

    std::unordered_map<std::string, Sexy::Image*> mCache;
};

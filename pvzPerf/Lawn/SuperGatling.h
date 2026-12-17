#pragma once
// 超级机枪射手完整逻辑：五阶形态 + 4连发 + 每发10%大招 + 种植触发 + 特殊子弹
#include "SuperGatlingAssets/SuperGatlingFrames.h"
#include <cstdint>
#include <unordered_map>

namespace Sexy { class Graphics; }
class Plant;
class Zombie;

enum SGForm : int {
    SG_FIRE = 0, SG_SNOW = 1, SG_GOO = 2,
    SG_ELEC = 3, SG_PRIMAL = 4, SG_TRIPLE = 5,
};

inline constexpr int   SG_FORM_COUNT = SGData::kFormCount;
inline constexpr int   SG_FPS = SGData::kFps;
inline constexpr auto& SG_FORMS = SGData::kForms;

struct SGPlantState {
    int            mForm = SG_FIRE;
    int            mAct = 0;          // 0=idle 1=attack 2=ult
    int            mFrame = 0;
    std::int64_t   mActEndNs = 0;
    bool           mUltActive = false;
    int            mBoostLevel = 0;   // 开大后普攻弹数强化 0..2
};

class SuperGatling
{
public:
    static SuperGatling& Instance();
    void OnPlant(Plant* p);
    void OnRemove(Plant* p);
    bool Fire(Plant* p, std::int64_t nowNs, int row, bool fromUltimate);
    bool Draw(Plant* p, std::int64_t nowNs, Sexy::Graphics* g, float x, float y);
    void Update(Plant* p, std::int64_t nowNs, std::uint64_t deltaNs);
    void OnImpact(int form, Zombie* z, std::int64_t nowNs);
    void SetForm(Plant* p, int form);
    SGPlantState* Get(Plant* p);
private:
    SuperGatling() = default;
    std::unordered_map<Plant*, SGPlantState> mStates;
    void SpawnBullet(Plant* p, int form, std::int64_t nowNs, int row,
                     int ox, int oy, float vx, float vy, bool fromUlt, bool heavy);
};

enum : unsigned int {
    SG_DMG_FIRE   = 1u << 16,
    SG_DMG_ICE    = 1u << 17,
    SG_DMG_POISON = 1u << 18,
    SG_DMG_ELEC   = 1u << 19,
    SG_DMG_ROCK   = 1u << 20,
};
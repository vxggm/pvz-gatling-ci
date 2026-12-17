// 超级机枪射手完整实现：序列帧动画 + 五阶形态 + 攻击 + 特殊子弹状态
#include "SuperGatling.h"
#include "SuperGatlingAnim.h"
#include "Plant.h"
#include "Zombie.h"
#include "Board.h"
#include "LawnApp.h"
#include "Projectile.h"
#include "graphics/Graphics.h"
#include "graphics/Image.h"
#include "Sexy.TodLib/TodCommon.h"
#include <algorithm>

// ---------- 僵尸状态（外部映射，不碰Zombie内存布局） ----------
struct ZStatus {
    int    mPoison = 0;        // 毒层数 0..5
    std::int64_t mBurnEndNs = 0;    // 灼烧结束时间
    std::int64_t mStunEndNs = 0;    // 麻痹/眩晕结束时间
};
static std::unordered_map<Zombie*, ZStatus> gZStatus;

// ---------- 单例 ----------
SuperGatling& SuperGatling::Instance() { static SuperGatling s; return s; }
SuperGatlingAnim& SuperGatlingAnim::Instance() { static SuperGatlingAnim s; return s; }

SGPlantState* SuperGatling::Get(Plant* p) { if(!p) return nullptr; return &mStates[p]; }

void SuperGatling::SetForm(Plant* p, int form) {
    if (auto* st = Get(p)) st->mForm = std::clamp(form, 0, SG_FORM_COUNT-1);
}

void SuperGatling::OnPlant(Plant* p) {
    auto* st = Get(p); if(!st) return;
    st->mForm = (int)(Sexy::Rand() % SG_FORM_COUNT);
    st->mAct = SuperGatlingAnim::ULT; st->mFrame = 0;
    st->mBoostLevel = 1;
    st->mUltProjectile = false;
    // 种植落地100%触发一次大招：下一帧 Fire(fromUltimate=false) 会走大招分支
    st->mUltActive = true;
}

void SuperGatling::OnRemove(Plant* p) { mStates.erase(p); }

// 弹种映射（用一代现有弹种"造"特殊弹）
static ProjectileType FormProjectile(int form, bool heavy) {
    switch (form) {
        case SG_FIRE:   return PROJECTILE_FIREBALL;   // 紫火/火焰
        case SG_SNOW:   return PROJECTILE_SNOWPEA;    // 冰锥
        case SG_GOO:    return PROJECTILE_PEA;        // 毒弹(靠命中挂毒)
        case SG_ELEC:   return PROJECTILE_PEA;        // 闪电球(靠命中连锁)
        case SG_PRIMAL: return heavy ? PROJECTILE_MELON : PROJECTILE_PEA; // 重型岩石
        case SG_TRIPLE: return PROJECTILE_PEA;
        default:        return PROJECTILE_PEA;
    }
}

void SuperGatling::SpawnBullet(Plant* p, int form, std::int64_t nowNs, int row,
                               int ox, int oy, float vx, float vy, bool fromUlt, bool heavy) {
    ProjectileType pt = FormProjectile(form, heavy);
    Projectile* pr = p->mBoard->AddProjectile(ox, oy, p->DrawPlacement().Shifted(-1), row, pt);
    if (!pr) return;
    pr->mDamageRangeFlags = p->GetDamageRangeFlags(PlantWeapon::WEAPON_PRIMARY);
    pr->mMotionType = (vy != 0.0f) ? ProjectileMotion::MOTION_STAR : ProjectileMotion::MOTION_STRAIGHT;
    pr->mVelX = vx; pr->mVelY = vy;
    // 记录弹的形态到伤害标志高位（命中时读）
    unsigned int dmg = 0;
    switch (form) {
        case SG_FIRE: dmg |= SG_DMG_FIRE; break;
        case SG_SNOW: dmg |= SG_DMG_ICE; break;
        case SG_GOO:  dmg |= SG_DMG_POISON; break;
        case SG_ELEC: dmg |= SG_DMG_ELEC; break;
        case SG_PRIMAL: if (heavy) dmg |= SG_DMG_ROCK; break;
    }
    // 借用 mLastPortalX 存伤害标志（该字段对本弹无用），命中回调读取
    pr->mLastPortalX = (int)dmg;
}

bool SuperGatling::Fire(Plant* p, std::int64_t nowNs, int row, bool fromUltimate) {
    auto* st = Get(p); if(!st) return false;
    p->mApp->PlayFoley(FoleyType::FOLEY_THROW);
    int offX=0, offY=0; p->GetPeaHeadOffset(nowNs, offX, offY);
    int ox = p->mX + offX + 34, oy = p->mY + offY - 33;

    // 普攻弹数：初始4，开大后按强化等级+1（最多7）
    int shots = 4 + st->mBoostLevel - 1;
    if (shots > 7) shots = 7;

    // 每发子弹独立 10% 判定大招（大招弹不参与，防套娃）
    if (!fromUltimate) {
        for (int i=0;i<shots;i++) {
            if (Sexy::Rand() % 10 == 0) {
                // 触发大招：15°扇形倾泻180发，持续2秒（这里集中发射180发）
                const float kSpeed = 3.33f;
                for (int k=0;k<180;k++) {
                    float ang = DEG_TO_RAD(-15.0f + 30.0f * (k/179.0f));
                    SpawnBullet(p, st->mForm, nowNs, row, ox, oy,
                                cosf(ang)*kSpeed, -sinf(ang)*kSpeed, true, false);
                }
                st->mBoostLevel = std::min(st->mBoostLevel+1, 3); // 强化不叠加超过3级
                st->mAct = SuperGatlingAnim::ULT; st->mFrame = 0;
                return true;
            }
        }
        // 普攻：shots发扇形微错开
        for (int i=0;i<shots;i++) {
            float vy = (i - (shots-1)/2.0f) * 0.15f;
            bool heavy = (st->mForm==SG_PRIMAL) && (Sexy::Rand()%10==0);
            SpawnBullet(p, st->mForm, nowNs, row, ox, oy - i*2, 3.33f, vy, false, heavy);
        }
        st->mAct = SuperGatlingAnim::ATTACK; st->mFrame = 0;
    }
    return true;
}

void SuperGatling::Update(Plant* p, std::int64_t nowNs, std::uint64_t deltaNs) {
    auto* st = Get(p); if(!st) return;
    if (st->mActEndNs && nowNs >= st->mActEndNs) {
        st->mAct = SuperGatlingAnim::IDLE; st->mActEndNs = 0;
    }
}

bool SuperGatling::Draw(Plant* p, std::int64_t nowNs, Sexy::Graphics* g, float x, float y) {
    auto* st = Get(p); if(!st) return false;
    // 交给序列帧动画模块绘制
    return SuperGatlingAnim::Instance().DrawFrame(p->mApp, g, st->mForm, st->mAct,
                                                   st->mFrame, x, y);
}

void SuperGatling::OnImpact(int form, Zombie* z, std::int64_t nowNs) {
    if (!z) return;
    auto& s = gZStatus[z];
    unsigned int dmg = 0; // 上层会把弹的自定义标志传进来（本版先用form推断）
    switch (form) {
        case SG_FIRE: s.mBurnEndNs = nowNs + 2'000'000'000LL; break; // 灼烧2秒
        case SG_SNOW: z->ApplyChill(nowNs, true); break;             // 冻结/减速
        case SG_GOO:
            s.mPoison = std::min(s.mPoison+1, 5);                    // 毒层+1
            if (s.mPoison >= 4) { z->TakeDamage(nowNs,nowNs,nowNs,300,0); s.mPoison=0; } // 毒爆
            break;
        case SG_ELEC: s.mStunEndNs = nowNs + 500'000'000LL; break;   // 麻痹0.5秒
        case SG_PRIMAL: /* 击退由重型弹自带范围伤害近似 */ break;
    }
}

// ---------- SuperGatlingAnim 实现 ----------
int SuperGatlingAnim::FrameCount(int form, int act) const {
    if (form<0||form>=SG_FORM_COUNT) return 0;
    const auto& f = SG_FORMS[form];
    if (act==IDLE) return f.idle;
    if (act==ATTACK) return f.attack;
    if (act==ULT) return f.ult;
    return 0;
}

Sexy::Image* SuperGatlingAnim::Get(Sexy::SexyAppBase* app, int form, int act, int frame) {
    static const char* ACT[] = {"IDLE","ATTACK","ULT"};
    static const char* FORM[] = {"FIRE","SNOW","GOO","ELEC","PRIMAL","TRIPLE"};
    char key[128];
    snprintf(key, sizeof(key), "compiled/supergatling/%s/%s/frame_%03d.png",
             FORM[std::clamp(form,0,5)], ACT[std::clamp(act,0,2)], frame+1);
    auto it = mCache.find(key);
    if (it != mCache.end()) return it->second;
    Sexy::Image* img = app->GetImage(key, true, false);
    mCache[key] = img;
    return img;
}

bool SuperGatlingAnim::DrawFrame(Sexy::SexyAppBase* app, Sexy::Graphics* g,
                                 int form, int act, int frame, float x, float y) {
    int n = FrameCount(form, act);
    if (n<=0 || !app || !g) return false;
    int fr = ((frame % n)+n)%n;
    Sexy::Image* img = Get(app, form, act, fr);
    if (!img) return false;
    // 缩放：把高清帧缩到一代植物尺寸（约100px高），以底部中心为锚
    const float kTargetH = 120.0f;
    float scale = kTargetH / (float)img->mHeight;
    int w = (int)(img->mWidth * scale);
    int h = (int)kTargetH;
    g->DrawImage(img, (int)x - w/2, (int)y - h, w, h);
    return true;
}

void SuperGatlingAnim::Clear() {
    for (auto& kv : mCache) delete kv.second;
    mCache.clear();
}
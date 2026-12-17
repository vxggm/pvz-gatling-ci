#pragma once

#include <cstdint>

#include "ConstEnums.h"
constexpr const double PI = 3.141592653589793;

// ============================================================
// ■ 常数
// ============================================================
const int			BOARD_WIDTH = 800;
const int			BOARD_HEIGHT = 600;
const int			WIDE_BOARD_WIDTH = 800;
const int			BOARD_OFFSET = 220;
const int			BOARD_EDGE = -100;
const int			BOARD_IMAGE_WIDTH_OFFSET = 1180;
const int           BOARD_ICE_START = 800;
const int           LAWN_XMIN = 40;
const int           LAWN_YMIN = 80;
const int           HIGH_GROUND_HEIGHT = 30;

const int           SEEDBANK_MAX = 10;
const int           SEED_BANK_OFFSET_X = 0;
const int           SEED_BANK_OFFSET_X_END = 10;
const int           SEED_CHOOSER_OFFSET_Y = 516;
const int           SEED_PACKET_WIDTH = 50;
const int           SEED_PACKET_HEIGHT = 70;
const int           IMITATER_DIALOG_WIDTH = 500;
const int           IMITATER_DIALOG_HEIGHT = 600;

// ============================================================
// ■ 关卡相关
// ============================================================
const int			ADVENTURE_AREAS = 5;
const int			LEVELS_PER_AREA = 10;
const int           NUM_LEVELS = ADVENTURE_AREAS * LEVELS_PER_AREA;
const int			FINAL_LEVEL = NUM_LEVELS;
const int           FLAG_RAISE_TIME = 100;
const int           LAST_STAND_FLAGS = 5;
const int           ZOMBIE_COUNTDOWN_FIRST_WAVE = 1800;
const int           ZOMBIE_COUNTDOWN = 2500;
const int           ZOMBIE_COUNTDOWN_RANGE = 600;
const int           ZOMBIE_COUNTDOWN_BEFORE_FLAG = 4500;
const int           ZOMBIE_COUNTDOWN_BEFORE_REPICK = 5499;
const int           ZOMBIE_COUNTDOWN_MIN = 400;
const int           FOG_BLOW_RETURN_TIME = 2000;
const int           SUN_COUNTDOWN = 425;
const int           SUN_COUNTDOWN_RANGE = 275;
const int           SUN_COUNTDOWN_MAX = 950;
const int           SURVIVAL_NORMAL_FLAGS = 5;
const int           SURVIVAL_HARD_FLAGS = 10;

// ============================================================
// ■ 商店相关
// ============================================================
const int           STORESCREEN_ITEMOFFSET_1_X = 422;
const int           STORESCREEN_ITEMOFFSET_1_Y = 206;
const int           STORESCREEN_ITEMOFFSET_2_X = 372;
const int           STORESCREEN_ITEMOFFSET_2_Y = 310;
const int           STORESCREEN_ITEMSIZE = 74;
const int           STORESCREEN_COINBANK_X = 650;
const int           STORESCREEN_COINBANK_Y = 559;
const int           STORESCREEN_PAGESTRING_X = 470;
const int           STORESCREEN_PAGESTRING_Y = 500;

inline constexpr int MAX_GRID_SIZE_Y = 6;
inline constexpr int kPoolSparkleRow = 2;

struct GroundDrawPosition
{
    static constexpr unsigned kTail = MAX_GRID_SIZE_Y;
    static constexpr unsigned kPassCount = kTail + 1;
    static constexpr unsigned kCrater = 1;
    static constexpr unsigned kIce = 2;
    static constexpr unsigned kShadow = 3;

    unsigned mPass;
    unsigned mPosition;

    static constexpr GroundDrawPosition Decode(int theLegacyOrder)
    {
        const unsigned anOffset = static_cast<unsigned>(theLegacyOrder) - RENDER_LAYER_GROUND;
        if (anOffset >= RENDER_LAYER_LAWN - RENDER_LAYER_GROUND)
            return {kPassCount, 0};
        const unsigned aRow = anOffset / RENDER_LAYER_ROW_OFFSET;
        const unsigned aPass = aRow < kTail ? aRow : kTail;
        return {aPass, anOffset - aPass * RENDER_LAYER_ROW_OFFSET};
    }

    constexpr bool IsValid() const { return mPass < kPassCount; }
    constexpr int LegacyOrder() const
    {
        return RENDER_LAYER_GROUND + static_cast<int>(mPass) * RENDER_LAYER_ROW_OFFSET + static_cast<int>(mPosition);
    }
};
static_assert(RENDER_LAYER_LAWN - RENDER_LAYER_GROUND - GroundDrawPosition::kTail * RENDER_LAYER_ROW_OFFSET <= UINT16_MAX);

struct LawnApproachPosition
{
    static constexpr unsigned kGrave = RENDER_LAYER_GRAVE_STONE - RENDER_LAYER_LAWN;
    static constexpr unsigned kSquirrel = kGrave + 1;
    static constexpr unsigned kChimney = kGrave + 2;
    static constexpr unsigned kTombstone = kGrave + 3;
    static constexpr unsigned kDoorMaskFlat = kChimney;
    static constexpr unsigned kDoorMaskRoof = kGrave + 4;
    static constexpr unsigned kGraveRise = kGrave + 4;
    static constexpr unsigned kDaisy = kGrave + 5;
    static constexpr unsigned kBossTrail = kGrave + 6;
    static constexpr unsigned kBungee = kGrave + 7;
    static constexpr unsigned kSquishedPlant = kGrave + 8;
    static constexpr unsigned kRake = kGrave + 9;

    unsigned mRow;
    unsigned mPosition;

    static constexpr LawnApproachPosition Decode(int theLegacyOrder)
    {
        const unsigned anOffset = static_cast<unsigned>(theLegacyOrder) - RENDER_LAYER_LAWN;
        return {anOffset / RENDER_LAYER_ROW_OFFSET, anOffset % RENDER_LAYER_ROW_OFFSET};
    }

    constexpr bool IsValid() const
    {
        return mRow < MAX_GRID_SIZE_Y && mPosition < RENDER_LAYER_PLANT - RENDER_LAYER_LAWN;
    }

    constexpr int LegacyOrder() const
    {
        return RENDER_LAYER_LAWN + static_cast<int>(mRow) * RENDER_LAYER_ROW_OFFSET + static_cast<int>(mPosition);
    }
};

struct PlantForegroundPosition
{
    unsigned mRow;
    unsigned mPosition;

    static constexpr PlantForegroundPosition Decode(int theLegacyOrder)
    {
        const unsigned anOffset = static_cast<unsigned>(theLegacyOrder) - RENDER_LAYER_PLANT;
        return {anOffset / RENDER_LAYER_ROW_OFFSET, anOffset % RENDER_LAYER_ROW_OFFSET};
    }

    constexpr int LegacyOrder() const
    {
        return RENDER_LAYER_PLANT + static_cast<int>(mRow) * RENDER_LAYER_ROW_OFFSET + static_cast<int>(mPosition);
    }

    constexpr bool IsValid() const
    {
        return mRow < MAX_GRID_SIZE_Y && mPosition < RENDER_LAYER_ZOMBIE - RENDER_LAYER_PLANT;
    }
};

struct ZombieForegroundPosition
{
    static constexpr unsigned kDrop = 4;
    static constexpr unsigned kLastFixedEffect = 10;
    static constexpr unsigned kBossBody = RENDER_LAYER_BOSS - RENDER_LAYER_ZOMBIE + 2;
    static constexpr unsigned kBossBackArm = kBossBody + 1;

    unsigned mRow;
    unsigned mPosition;

    static constexpr ZombieForegroundPosition Decode(int theLegacyOrder)
    {
        const unsigned anOffset = static_cast<unsigned>(theLegacyOrder) - RENDER_LAYER_ZOMBIE;
        return {anOffset / RENDER_LAYER_ROW_OFFSET, anOffset % RENDER_LAYER_ROW_OFFSET};
    }

    constexpr bool IsValid() const
    {
        return mRow < MAX_GRID_SIZE_Y && mPosition < RENDER_LAYER_PROJECTILE - RENDER_LAYER_ZOMBIE;
    }

    constexpr int LegacyOrder() const
    {
        return RENDER_LAYER_ZOMBIE + static_cast<int>(mRow) * RENDER_LAYER_ROW_OFFSET + static_cast<int>(mPosition);
    }
};

struct PostFlightDrawPosition
{
    static constexpr unsigned kStart = RENDER_LAYER_PROJECTILE - RENDER_LAYER_LAWN;
    static constexpr int kMower = RENDER_LAYER_LAWN_MOWER - RENDER_LAYER_PROJECTILE;
    static constexpr int kRowEffect = RENDER_LAYER_PARTICLE - RENDER_LAYER_PROJECTILE;

    unsigned mRow;
    unsigned mPosition;

    static constexpr PostFlightDrawPosition Decode(int theOrder)
    {
        const unsigned anOffset = static_cast<unsigned>(theOrder) - RENDER_LAYER_LAWN;
        return {anOffset / RENDER_LAYER_ROW_OFFSET, anOffset % RENDER_LAYER_ROW_OFFSET - kStart};
    }

    constexpr bool IsValid() const
    {
        return mRow < MAX_GRID_SIZE_Y && mPosition < RENDER_LAYER_ROW_OFFSET - kStart;
    }

    constexpr int LegacyOrder() const
    {
        return RENDER_LAYER_PROJECTILE + static_cast<int>(mRow) * RENDER_LAYER_ROW_OFFSET + static_cast<int>(mPosition);
    }
};

enum class BoardBoundaryPass : std::uint8_t
{
    BeforeBackdrop, BeforeBottomUi, BeforeGround, OffLawnBeforeOverlay, OffLawnAfterOverlay, Count
};
inline constexpr auto kBoardBoundaryPassCount = static_cast<unsigned>(BoardBoundaryPass::Count);

struct BoardBoundaryPosition
{
    static constexpr int kOffLawnStart = RENDER_LAYER_LAWN + MAX_GRID_SIZE_Y * RENDER_LAYER_ROW_OFFSET;
    static constexpr int kOffLawnOverlay = RENDER_LAYER_PROJECTILE + MAX_GRID_SIZE_Y * RENDER_LAYER_ROW_OFFSET;

    BoardBoundaryPass mPass;
    int mPosition;

    static constexpr BoardBoundaryPosition Decode(int theLegacyOrder)
    {
        if (theLegacyOrder < RENDER_LAYER_UI_BOTTOM)
            return {BoardBoundaryPass::BeforeBackdrop, theLegacyOrder};
        if (theLegacyOrder == RENDER_LAYER_UI_BOTTOM)
            return {BoardBoundaryPass::BeforeBottomUi, 0};
        if (theLegacyOrder < RENDER_LAYER_GROUND)
            return {BoardBoundaryPass::BeforeGround, theLegacyOrder - (RENDER_LAYER_UI_BOTTOM + 1)};
        if (theLegacyOrder < kOffLawnStart || theLegacyOrder >= RENDER_LAYER_TOP - 1)
            return {BoardBoundaryPass::Count, 0};
        if (theLegacyOrder < kOffLawnOverlay)
            return {BoardBoundaryPass::OffLawnBeforeOverlay, theLegacyOrder - kOffLawnStart};
        return {BoardBoundaryPass::OffLawnAfterOverlay, theLegacyOrder - kOffLawnOverlay};
    }

    constexpr bool IsValid() const { return mPass != BoardBoundaryPass::Count; }

    constexpr int LegacyOrder() const
    {
        switch (mPass)
        {
        case BoardBoundaryPass::BeforeBackdrop: return mPosition;
        case BoardBoundaryPass::BeforeBottomUi: return RENDER_LAYER_UI_BOTTOM;
        case BoardBoundaryPass::BeforeGround: return RENDER_LAYER_UI_BOTTOM + 1 + mPosition;
        case BoardBoundaryPass::OffLawnBeforeOverlay: return kOffLawnStart + mPosition;
        case BoardBoundaryPass::OffLawnAfterOverlay: return kOffLawnOverlay + mPosition;
        case BoardBoundaryPass::Count: return mPosition;
        }
        return mPosition;
    }
};

enum class ScreenDrawPass : std::uint8_t { LawnTop, Fog, Weather, CoinBank, UiTop, AboveUi, AfterFade, Count };
inline constexpr auto kScreenDrawPassCount = static_cast<unsigned>(ScreenDrawPass::Count);

struct ScreenBoardPosition
{
    static constexpr int kStarts[kScreenDrawPassCount] = {
        RENDER_LAYER_TOP - 1, RENDER_LAYER_FOG, RENDER_LAYER_FOG + 3, RENDER_LAYER_COIN_BANK,
        RENDER_LAYER_UI_TOP, RENDER_LAYER_ABOVE_UI, RENDER_LAYER_SCREEN_FADE
    };

    ScreenDrawPass mPass;
    int mPosition;

    static constexpr ScreenBoardPosition Decode(int theOrder)
    {
        if (theOrder < kStarts[0])
            return {ScreenDrawPass::Count, 0};
        for (unsigned aPass = kScreenDrawPassCount; aPass != 0; --aPass)
            if (theOrder >= kStarts[aPass - 1])
                return {static_cast<ScreenDrawPass>(aPass - 1), theOrder - kStarts[aPass - 1]};
        return {ScreenDrawPass::Count, 0};
    }

    constexpr bool IsValid() const { return mPass != ScreenDrawPass::Count; }
    constexpr int LegacyOrder() const { return kStarts[static_cast<unsigned>(mPass)] + mPosition; }
};

// A normalized painter position. Each pass compares only its local position.
struct BoardDrawPlacement
{
    enum class Stage : std::uint8_t { Boundary, Ground, Approach, Plant, Zombie, PostFlight, Screen };

    Stage mStage;
    std::uint8_t mPass;
    int mPosition;

    static constexpr int kPlant = RENDER_LAYER_PLANT - RENDER_LAYER_LAWN;
    static constexpr int kZombie = RENDER_LAYER_ZOMBIE - RENDER_LAYER_LAWN;
    static constexpr int kProjectile = PostFlightDrawPosition::kStart;
    static constexpr int kRowEffect = kProjectile + PostFlightDrawPosition::kRowEffect;

    static constexpr BoardDrawPlacement Decode(int theLegacyOrder)
    {
        if (const auto p = GroundDrawPosition::Decode(theLegacyOrder); p.IsValid())
            return {Stage::Ground, static_cast<std::uint8_t>(p.mPass), static_cast<int>(p.mPosition)};
        if (const auto p = LawnApproachPosition::Decode(theLegacyOrder); p.IsValid())
            return {Stage::Approach, static_cast<std::uint8_t>(p.mRow), static_cast<int>(p.mPosition)};
        if (const auto p = PlantForegroundPosition::Decode(theLegacyOrder); p.IsValid())
            return {Stage::Plant, static_cast<std::uint8_t>(p.mRow), static_cast<int>(p.mPosition)};
        if (const auto p = ZombieForegroundPosition::Decode(theLegacyOrder); p.IsValid())
            return {Stage::Zombie, static_cast<std::uint8_t>(p.mRow), static_cast<int>(p.mPosition)};
        if (const auto p = PostFlightDrawPosition::Decode(theLegacyOrder); p.IsValid())
            return {Stage::PostFlight, static_cast<std::uint8_t>(p.mRow), static_cast<int>(p.mPosition)};
        if (const auto p = ScreenBoardPosition::Decode(theLegacyOrder); p.IsValid())
            return {Stage::Screen, static_cast<std::uint8_t>(p.mPass), p.mPosition};

        const auto p = BoardBoundaryPosition::Decode(theLegacyOrder);
        return {Stage::Boundary, static_cast<std::uint8_t>(p.mPass), p.mPosition};
    }

    static constexpr BoardDrawPlacement LawnRow(int theRow, int theOffset)
    {
        if (static_cast<unsigned>(theRow) >= MAX_GRID_SIZE_Y ||
            static_cast<unsigned>(theOffset) >= RENDER_LAYER_ROW_OFFSET)
            return BoardDrawPlacement{Stage::Approach, 0, 0}.Shifted(static_cast<std::int64_t>(theRow) * RENDER_LAYER_ROW_OFFSET + theOffset);
        const auto row = static_cast<std::uint8_t>(theRow);
        if (theOffset < kPlant)
            return {Stage::Approach, row, theOffset};
        if (theOffset < kZombie)
            return {Stage::Plant, row, theOffset - kPlant};
        if (theOffset < kProjectile)
            return {Stage::Zombie, row, theOffset - kZombie};
        return {Stage::PostFlight, row, theOffset - kProjectile};
    }

    static constexpr BoardDrawPlacement GroundRow(int theRow, int thePosition)
    {
        if (static_cast<unsigned>(theRow) <= GroundDrawPosition::kTail &&
            static_cast<unsigned>(thePosition) < RENDER_LAYER_ROW_OFFSET)
            return {Stage::Ground, static_cast<std::uint8_t>(theRow), thePosition};
        return BoardDrawPlacement{Stage::Ground, 0, 0}.Shifted(static_cast<std::int64_t>(theRow) * RENDER_LAYER_ROW_OFFSET + thePosition);
    }

    static constexpr BoardDrawPlacement GroundShadow(int theRow)
    {
        return GroundRow(theRow, GroundDrawPosition::kShadow);
    }

    static constexpr BoardDrawPlacement OnScreen(ScreenDrawPass thePass, int thePosition = 0)
    {
        return {Stage::Screen, static_cast<std::uint8_t>(thePass), thePosition};
    }

    static constexpr BoardDrawPlacement BeforeBackdrop()
    {
        return {Stage::Boundary, static_cast<std::uint8_t>(BoardBoundaryPass::BeforeBackdrop), 0};
    }

    static constexpr BoardDrawPlacement BeforeGround(int thePosition)
    {
        return {Stage::Boundary, static_cast<std::uint8_t>(BoardBoundaryPass::BeforeGround), thePosition};
    }

    constexpr BoardDrawPlacement Shifted(std::int64_t theOffset) const
    {
        auto result = *this;
        auto position = static_cast<std::int64_t>(mPosition) + theOffset;
        while (position < 0 && result.PassOrder() != 0)
        {
            result = StartOfPass(result.PassOrder() - 1);
            position += result.PassEnd();
        }
        while (position >= result.PassEnd())
        {
            if (result.PassOrder() == kLastPass)
                return {result.mStage, result.mPass, static_cast<int>(result.PassEnd() - 1)};
            position -= result.PassEnd();
            result = StartOfPass(result.PassOrder() + 1);
        }
        result.mPosition = static_cast<int>(position < INT32_MIN ? INT32_MIN : position);
        return result;
    }

    constexpr int LegacyOrder() const
    {
        const unsigned pos = static_cast<unsigned>(mPosition);
        switch (mStage)
        {
        case Stage::Boundary: return BoardBoundaryPosition{static_cast<BoardBoundaryPass>(mPass), mPosition}.LegacyOrder();
        case Stage::Ground: return GroundDrawPosition{mPass, pos}.LegacyOrder();
        case Stage::Approach: return LawnApproachPosition{mPass, pos}.LegacyOrder();
        case Stage::Plant: return PlantForegroundPosition{mPass, pos}.LegacyOrder();
        case Stage::Zombie: return ZombieForegroundPosition{mPass, pos}.LegacyOrder();
        case Stage::PostFlight: return PostFlightDrawPosition{mPass, pos}.LegacyOrder();
        case Stage::Screen: return ScreenBoardPosition{static_cast<ScreenDrawPass>(mPass), mPosition}.LegacyOrder();
        }
        return 0;
    }

    constexpr bool operator<(const BoardDrawPlacement& theOther) const
    {
        if (mStage == theOther.mStage && mPass == theOther.mPass)
            return mPosition < theOther.mPosition;
        return PassOrder() < theOther.PassOrder();
    }

private:
    static constexpr int kLawnPassesPerRow = 4;
    static constexpr int kFirstGroundPass = static_cast<int>(BoardBoundaryPass::OffLawnBeforeOverlay);
    static constexpr int kFirstLawnPass = kFirstGroundPass + GroundDrawPosition::kPassCount;
    static constexpr int kFirstOffLawnPass = kFirstLawnPass + MAX_GRID_SIZE_Y * kLawnPassesPerRow;
    static constexpr int kFirstScreenPass = kFirstOffLawnPass + kBoardBoundaryPassCount - kFirstGroundPass;
    static constexpr int kLastPass = kFirstScreenPass + kScreenDrawPassCount - 1;

    constexpr int PassOrder() const
    {
        switch (mStage)
        {
        case Stage::Boundary: return mPass < kFirstGroundPass ? mPass : kFirstOffLawnPass + mPass - kFirstGroundPass;
        case Stage::Ground: return kFirstGroundPass + mPass;
        case Stage::Approach: return kFirstLawnPass + mPass * kLawnPassesPerRow;
        case Stage::Plant: return kFirstLawnPass + mPass * kLawnPassesPerRow + 1;
        case Stage::Zombie: return kFirstLawnPass + mPass * kLawnPassesPerRow + 2;
        case Stage::PostFlight: return kFirstLawnPass + mPass * kLawnPassesPerRow + 3;
        case Stage::Screen: return kFirstScreenPass + mPass;
        }
        return 0;
    }

    static constexpr BoardDrawPlacement StartOfPass(int thePass)
    {
        if (thePass < kFirstGroundPass)
            return {Stage::Boundary, static_cast<std::uint8_t>(thePass), 0};
        if (thePass < kFirstLawnPass)
            return {Stage::Ground, static_cast<std::uint8_t>(thePass - kFirstGroundPass), 0};
        if (thePass < kFirstOffLawnPass)
        {
            constexpr Stage stages[]{Stage::Approach, Stage::Plant, Stage::Zombie, Stage::PostFlight};
            const int lawnPass = thePass - kFirstLawnPass;
            return {stages[lawnPass % kLawnPassesPerRow], static_cast<std::uint8_t>(lawnPass / kLawnPassesPerRow), 0};
        }
        if (thePass < kFirstScreenPass)
            return {Stage::Boundary, static_cast<std::uint8_t>(kFirstGroundPass + thePass - kFirstOffLawnPass), 0};
        return {Stage::Screen, static_cast<std::uint8_t>(thePass - kFirstScreenPass), 0};
    }

    constexpr std::int64_t PassEnd() const
    {
        switch (mStage)
        {
        case Stage::Boundary:
            switch (static_cast<BoardBoundaryPass>(mPass))
            {
            case BoardBoundaryPass::BeforeBackdrop: return RENDER_LAYER_UI_BOTTOM;
            case BoardBoundaryPass::BeforeBottomUi: return 1;
            case BoardBoundaryPass::BeforeGround: return RENDER_LAYER_GROUND - (RENDER_LAYER_UI_BOTTOM + 1);
            case BoardBoundaryPass::OffLawnBeforeOverlay:
                return BoardBoundaryPosition::kOffLawnOverlay - BoardBoundaryPosition::kOffLawnStart;
            case BoardBoundaryPass::OffLawnAfterOverlay:
                return ScreenBoardPosition::kStarts[0] - BoardBoundaryPosition::kOffLawnOverlay;
            case BoardBoundaryPass::Count: break;
            }
            break;
        case Stage::Ground:
            return mPass < GroundDrawPosition::kTail ? RENDER_LAYER_ROW_OFFSET :
                RENDER_LAYER_LAWN - RENDER_LAYER_GROUND - GroundDrawPosition::kTail * RENDER_LAYER_ROW_OFFSET;
        case Stage::Approach: return kPlant;
        case Stage::Plant: return kZombie - kPlant;
        case Stage::Zombie: return kProjectile - kZombie;
        case Stage::PostFlight: return RENDER_LAYER_ROW_OFFSET - kProjectile;
        case Stage::Screen:
            return mPass + 1 < kScreenDrawPassCount ?
                ScreenBoardPosition::kStarts[mPass + 1] - ScreenBoardPosition::kStarts[mPass] :
                static_cast<std::int64_t>(INT32_MAX) + 1 - ScreenBoardPosition::kStarts[mPass];
        }
        return 0;
    }
};

#pragma once

#include "GpuTypes.h"
#include "misc/SexyVector.h"
#include <cstdint>

namespace Sexy {

struct GpuTexturedQuad {
    const SexyVector2 (&points)[4];
    float u0, v0, u1, v1;
    uint32_t tint, samplingFlags, sampler;
};

// The clipped and unclipped entries preserve their original triangle diagonals.
template<class WriteVertex>
void WriteTexturedQuad(const GpuTexturedQuad& quad, bool clipped, uint32_t slot, WriteVertex write)
{
    const float red = ((quad.tint >> 16) & 0xff) / 255.0f;
    const float green = ((quad.tint >> 8) & 0xff) / 255.0f;
    const float blue = (quad.tint & 0xff) / 255.0f;
    const float alpha = (quad.tint >> 24) / 255.0f;
    static constexpr unsigned int order[2][4]{{0, 1, 2, 3}, {1, 3, 0, 2}};
    for (const auto index : order[clipped]) {
        const auto& point = quad.points[index];
        write(GpuVertex{point.x, point.y, red, green, blue, alpha,
            (index & 2) ? quad.u1 : quad.u0, (index & 1) ? quad.v1 : quad.v0,
            slot, quad.sampler});
    }
}

}

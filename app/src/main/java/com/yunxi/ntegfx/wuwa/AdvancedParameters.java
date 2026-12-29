// Adapted for NteGfxAssistant from Wuthering Visuals (Apache-2.0), 2026 云熙遇椿.
package com.yunxi.ntegfx.wuwa;

import com.yunxi.ntegfx.R;

import java.util.Arrays;
import java.util.List;

/** 高级设置中的模型、贴图、缓存与距离选项。 */
final class AdvancedParameters {
    private AdvancedParameters() {}

    private static final String[] TIERS = {"低", "中", "高", "极致（谨慎）", "极限（谨慎）"};

    static List<QualityParameter.Entry> entries() {
        return Arrays.asList(
                // Store the tier only. The game supplies the baseline for each setting.
                QualityParameter.tierSwitch("static_mesh_detail", R.string.wuwa_param_static_mesh_detail,
                        QualityParameter.STATIC_MESH),
                QualityParameter.tierSwitch("distant_textures", R.string.wuwa_param_distant_textures,
                        QualityParameter.DISTANT_TEXTURES),
                QualityParameter.tierSwitch("vegetation_detail", R.string.wuwa_param_vegetation_detail,
                        QualityParameter.VEGETATION),
                QualityParameter.tierSwitch("texture_pool", R.string.wuwa_param_texture_pool,
                        QualityParameter.TEXTURE_POOL),
                QualityParameter.tierSwitch("mesh_pool", R.string.wuwa_param_mesh_pool,
                        QualityParameter.MESH_POOL),
                // Version 4.0 shares five independent choices with the game.
                new QualityParameter.Entry(
                        "render_distance",
                        R.string.wuwa_param_render_distance,
                        QualityParameter.Group.ADVANCED,
                        new String[] {QualityParameter.RENDER_DISTANCE},
                        new QualityTier[] {
                                new QualityTier("关"),
                                new QualityTier("开", "1"),
                        },
                        null, 0),

                // Older builds still use this single view scale.
                new QualityParameter.Entry(
                        "view_distance",
                        R.string.wuwa_param_view_distance,
                        QualityParameter.Group.ADVANCED,
                        new String[] {"r.ViewDistanceScale"},
                        tiers(new String[] {"2.0"}, new String[] {"4.0"},
                                new String[] {"6.0"}, new String[] {"8.0"},
                                new String[] {"10.0"}),
                        null, 3),

                // 植被密度：单独一行；原“植被质量”已删除。
                new QualityParameter.Entry(
                        "foliage_density",
                        R.string.wuwa_param_foliage_density,
                        QualityParameter.Group.ADVANCED,
                        new String[] {"foliage.DensityScale"},
                        tiers(
                                new String[] {"0.72"},
                                new String[] {"0.80"},
                                new String[] {"0.88"},
                                new String[] {"0.94"},
                                new String[] {"1.00"}),
                        null, 3),

                // 远景渲染：开=覆盖免Root高预设的 DeviceProfiles.ini；关=恢复原版。
                // 伪 key 只用于记录选择，不会写进 params.txt（下划线不匹配写入白名单）。
                new QualityParameter.Entry(
                        "far_render",
                        R.string.wuwa_param_far_render,
                        QualityParameter.Group.ADVANCED,
                        new String[] {"__far_render"},
                        new QualityTier[] {
                                new QualityTier("开", "1"),
                                new QualityTier("关", "0"),
                        },
                        null, 0));
    }

    private static QualityTier[] tiers(String[]... rows) {
        QualityTier[] result = new QualityTier[rows.length + 1];
        result[0] = new QualityTier("默认");
        for (int index = 0; index < rows.length; index++) {
            result[index + 1] = new QualityTier(TIERS[index], rows[index]);
        }
        return result;
    }
}

package sh.hnet.comfychair.model

/**
 * 软件自带的备选表：服务器还没给清单时（离线、还没连上、清单没到手）也有正确的选项可挑。
 * 顺序照服务器声明的那一份，不自己重排 —— 采样器按代次排列，换顺序等于让人重新找一遍。
 */
object SamplerOptions {
    val SAMPLERS = listOf(
        "euler", "euler_cfg_pp", "euler_ancestral", "euler_ancestral_cfg_pp",
        "heun", "heunpp2", "exp_heun_2_x0", "exp_heun_2_x0_sde",
        "dpm_2", "dpm_2_ancestral", "lms", "dpm_fast",
        "dpm_adaptive", "dpmpp_2s_ancestral", "dpmpp_2s_ancestral_cfg_pp",
        "dpmpp_sde", "dpmpp_sde_gpu", "dpmpp_2m", "dpmpp_2m_cfg_pp",
        "dpmpp_2m_sde", "dpmpp_2m_sde_gpu", "dpmpp_2m_sde_heun",
        "dpmpp_2m_sde_heun_gpu", "dpmpp_3m_sde", "dpmpp_3m_sde_gpu",
        "ddpm", "lcm", "ipndm", "ipndm_v", "deis", "cfgpp_ud10_ab",
        "res_multistep", "res_multistep_cfg_pp", "res_multistep_ancestral",
        "res_multistep_ancestral_cfg_pp", "gradient_estimation",
        "gradient_estimation_cfg_pp", "er_sde", "seeds_2", "seeds_3",
        "sa_solver", "sa_solver_pece", "ddim", "uni_pc", "uni_pc_bh2"
    )

    val SCHEDULERS = listOf(
        "simple", "sgm_uniform", "karras", "exponential", "ddim_uniform",
        "beta", "normal", "linear_quadratic", "kl_optimal"
    )

    val UPSCALE_METHODS = listOf(
        "nearest-exact", "bilinear", "area", "bicubic", "lanczos"
    )
}

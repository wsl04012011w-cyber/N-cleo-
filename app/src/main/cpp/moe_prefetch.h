#pragma once

#include <sys/mman.h>
#include <unistd.h>

#include <cstdint>
#include <cstring>
#include <vector>

#include "ggml.h"

// Modelo MoE maior que a RAM livre: os pesos ficam no arquivo (mmap) e cada especialista que falta seria lido aos
// pedacinhos, com as threads paradas. Assim que a camada escolhe seus especialistas, pede ao kernel os blocos inteiros.
// Usar como llama_context_params::cb_eval; devolver true em ffn_moe_topk faz o grafo calcular até ali e parar.
inline bool moe_prefetch_eval_cb(ggml_tensor * t, bool ask, void * /* user_data */) {
    if (!ask) return true;
    if (std::strncmp(t->name, "ffn_moe_topk", 12) == 0) return true;
    if (t->op != GGML_OP_MUL_MAT_ID) return false;

    const ggml_tensor * experts = t->src[0];
    const ggml_tensor * ids = t->src[2];
    if (std::strncmp(ids->name, "ffn_moe_topk", 12) != 0 || ids->type != GGML_TYPE_I32 ||
        ids->data == nullptr || experts->data == nullptr) {
        return false;
    }

    std::vector<bool> used(static_cast<size_t>(experts->ne[2]), false);
    for (int64_t row = 0; row < ids->ne[1]; ++row) {
        const auto * r = reinterpret_cast<const int32_t *>(static_cast<const char *>(ids->data) + row * ids->nb[1]);
        for (int64_t k = 0; k < ids->ne[0]; ++k) {
            if (r[k] >= 0 && r[k] < experts->ne[2]) used[static_cast<size_t>(r[k])] = true;
        }
    }

    static const uintptr_t page = static_cast<uintptr_t>(sysconf(_SC_PAGESIZE));
    const uintptr_t base = reinterpret_cast<uintptr_t>(experts->data);
    for (size_t e = 0; e < used.size(); ++e) {
        if (!used[e]) continue;
        const uintptr_t begin = (base + e * experts->nb[2]) & ~(page - 1);
        madvise(reinterpret_cast<void *>(begin), base + (e + 1) * experts->nb[2] - begin, MADV_WILLNEED);
    }
    return false;
}

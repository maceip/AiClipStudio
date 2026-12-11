plugins {
  alias(libs.plugins.android.ai.pack)
}

aiPack {
  packName.set("ai_pack_text_qwen3")
  dynamicDelivery {
    deliveryType.set("fast-follow")
  }
}

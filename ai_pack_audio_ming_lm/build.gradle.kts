plugins {
  alias(libs.plugins.android.ai.pack)
}

aiPack {
  packName.set("ai_pack_audio_ming_lm")
  dynamicDelivery {
    deliveryType.set("fast-follow")
  }
}

plugins {
  alias(libs.plugins.android.ai.pack)
}

aiPack {
  packName.set("ai_pack_video_ditto")
  dynamicDelivery {
    deliveryType.set("fast-follow")
  }
}

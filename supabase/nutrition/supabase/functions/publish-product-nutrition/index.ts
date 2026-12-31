const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const revisionPattern = /^sha256:[0-9a-f]{64}$/;

type PublicationInput = {
  nutritionFoodId?: unknown;
  catalogProductId?: unknown;
  publish?: unknown;
};

type TrustedProduct = {
  standardProductId: string;
  contentAmount: number;
  contentUnit: string;
  packageCount: number;
  revision: string;
};

type ProductReadPayload = {
  schemaVersion?: unknown;
  namespace?: unknown;
  products?: unknown;
};

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

function requiredEnvironment(name: string) {
  const value = Deno.env.get(name)?.trim();
  return value || null;
}

function baseUrl(value: string) {
  return value.replace(/\/+$/, "");
}

function validUuid(value: unknown): value is string {
  return typeof value === "string" && uuidPattern.test(value.trim());
}

function validFoodId(value: unknown): value is string {
  return typeof value === "string" && value.trim().length > 0 && value.trim().length <= 160;
}

function parseTrustedProduct(payload: ProductReadPayload, catalogProductId: string): TrustedProduct | null {
  if (payload.schemaVersion !== "product-read.v1" || payload.namespace !== "pricetrace") {
    return null;
  }
  if (!Array.isArray(payload.products) || payload.products.length !== 1) {
    return null;
  }
  const product = payload.products[0];
  if (!product || typeof product !== "object") return null;
  const row = product as Record<string, unknown>;
  const standard = row.standardProduct;
  const catalog = row.catalogProduct;
  if (!standard || typeof standard !== "object" || !catalog || typeof catalog !== "object") {
    return null;
  }
  const standardRow = standard as Record<string, unknown>;
  const catalogRow = catalog as Record<string, unknown>;
  const standardProductId = standardRow.id;
  const contentAmount = catalogRow.contentAmount;
  const packageCount = catalogRow.packageCount;
  const contentUnit = typeof catalogRow.contentUnit === "string"
    ? catalogRow.contentUnit.trim()
    : "";
  const revision = typeof row.revision === "string" ? row.revision.trim() : "";
  if (
    catalogRow.id !== catalogProductId ||
    !validUuid(standardProductId) ||
    typeof contentAmount !== "number" ||
    !Number.isFinite(contentAmount) ||
    contentAmount <= 0 ||
    !contentUnit ||
    typeof packageCount !== "number" ||
    !Number.isInteger(packageCount) ||
    packageCount <= 0 ||
    !revisionPattern.test(revision)
  ) {
    return null;
  }
  return {
    standardProductId: standardProductId.trim(),
    contentAmount,
    contentUnit,
    packageCount,
    revision,
  };
}

async function authenticateUser(
  supabaseUrl: string,
  publishableKey: string,
  authorization: string,
) {
  const response = await fetch(`${baseUrl(supabaseUrl)}/auth/v1/user`, {
    headers: { apikey: publishableKey, Authorization: authorization },
  });
  if (!response.ok) return null;
  const payload = await response.json().catch(() => null) as { id?: unknown } | null;
  const userId = payload?.id;
  return validUuid(userId) ? userId.trim() : null;
}

async function readTrustedPriceTraceProduct(
  priceTraceUrl: string,
  priceTracePublishableKey: string,
  catalogProductId: string,
) {
  const response = await fetch(`${baseUrl(priceTraceUrl)}/rest/v1/rpc/get_product_read_v1`, {
    method: "POST",
    headers: {
      apikey: priceTracePublishableKey,
      "Content-Type": "application/json",
      Accept: "application/json",
    },
    body: JSON.stringify({
      p_catalog_product_id: catalogProductId,
      p_query: null,
      p_limit: 1,
    }),
  });
  if (!response.ok) return { status: "unavailable" as const, product: null };
  const payload = await response.json().catch(() => null) as ProductReadPayload | null;
  const product = payload ? parseTrustedProduct(payload, catalogProductId) : null;
  return product
    ? { status: "ok" as const, product }
    : { status: "invalid" as const, product: null };
}

function publicationError(message: string) {
  if (message.includes("Nutrition basis does not match")) {
    return json({ error: "basis_mismatch", message: "영양 기준량과 PriceTrace 정확 규격이 일치하지 않습니다." }, 409);
  }
  if (message.includes("standard product") || message.includes("exact PriceTrace product link")) {
    return json({ error: "product_link_mismatch", message: "승인된 PriceTrace 정확 규격 연결을 다시 확인하세요." }, 409);
  }
  if (message.includes("required Nutrition values")) {
    return json({ error: "nutrition_incomplete", message: "공개에 필요한 영양성분을 모두 입력하세요." }, 409);
  }
  return json({ error: "publication_rejected", message: "영양정보 공개 요청이 거부되었습니다." }, 409);
}

Deno.serve(async (request) => {
  if (request.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const authorization = request.headers.get("Authorization")?.trim();
  if (!authorization) return json({ error: "authentication_required" }, 401);

  const supabaseUrl = requiredEnvironment("SUPABASE_URL");
  const publishableKey = requiredEnvironment("SUPABASE_ANON_KEY");
  const serviceRoleKey = requiredEnvironment("SUPABASE_SERVICE_ROLE_KEY");
  const priceTraceUrl = requiredEnvironment("PRICETRACE_SUPABASE_URL");
  const priceTracePublishableKey = requiredEnvironment("PRICETRACE_SUPABASE_PUBLISHABLE_KEY");
  if (!supabaseUrl || !publishableKey || !serviceRoleKey || !priceTraceUrl || !priceTracePublishableKey) {
    return json({ error: "publication_service_not_configured" }, 503);
  }

  const userId = await authenticateUser(supabaseUrl, publishableKey, authorization);
  if (!userId) return json({ error: "authentication_required" }, 401);

  const input = await request.json().catch(() => null) as PublicationInput | null;
  const nutritionFoodIdValue = input?.nutritionFoodId;
  const catalogProductIdValue = input?.catalogProductId;
  const publishValue = input?.publish;
  if (
    !validFoodId(nutritionFoodIdValue) ||
    !validUuid(catalogProductIdValue) ||
    typeof publishValue !== "boolean"
  ) {
    return json({ error: "invalid_publication_input" }, 400);
  }
  const nutritionFoodId = nutritionFoodIdValue.trim();
  const catalogProductId = catalogProductIdValue.trim();
  const publish = publishValue;

  let trustedProduct: TrustedProduct | null = null;
  if (publish) {
    const trustedResult = await readTrustedPriceTraceProduct(
      priceTraceUrl,
      priceTracePublishableKey,
      catalogProductId,
    );
    if (trustedResult.status === "unavailable") {
      return json({ error: "pricetrace_unavailable" }, 502);
    }
    if (!trustedResult.product) {
      return json({ error: "exact_product_not_verified" }, 409);
    }
    trustedProduct = trustedResult.product;
  }

  const publicationResponse = await fetch(
    `${baseUrl(supabaseUrl)}/rest/v1/rpc/set_product_nutrition_publication_v2`,
    {
      method: "POST",
      headers: {
        apikey: serviceRoleKey,
        Authorization: `Bearer ${serviceRoleKey}`,
        "Content-Type": "application/json",
        Accept: "application/json",
      },
      body: JSON.stringify({
        p_owner_id: userId,
        p_nutrition_food_id: nutritionFoodId,
        p_catalog_product_id: catalogProductId,
        p_standard_product_id: trustedProduct?.standardProductId ?? null,
        p_catalog_content_amount: trustedProduct?.contentAmount ?? null,
        p_catalog_content_unit: trustedProduct?.contentUnit ?? null,
        p_catalog_package_count: trustedProduct?.packageCount ?? null,
        p_catalog_product_revision: trustedProduct?.revision ?? null,
        p_publish: publish,
      }),
    },
  );
  const publicationBody = await publicationResponse.json().catch(() => null) as unknown;
  if (!publicationResponse.ok) {
    const message = publicationBody && typeof publicationBody === "object"
      && typeof (publicationBody as Record<string, unknown>).message === "string"
      ? (publicationBody as Record<string, string>).message
      : "";
    return publicationError(message);
  }
  if (!Array.isArray(publicationBody) || publicationBody.length !== 1) {
    return json({ error: "invalid_publication_response" }, 502);
  }
  const row = publicationBody[0];
  if (
    !row ||
    typeof row !== "object" ||
    (row as Record<string, unknown>).nutrition_food_id !== nutritionFoodId ||
    (row as Record<string, unknown>).catalog_product_id !== catalogProductId
  ) {
    return json({ error: "invalid_publication_response" }, 502);
  }
  return json(row);
});

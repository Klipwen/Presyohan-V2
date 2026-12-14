import React, { useState, useEffect } from 'react';
import { supabase } from '../../config/supabaseClient';
import SubscriptionOverrideModal from './SubscriptionOverrideModal.jsx';

export const TIER_ORDER_MAP = {
  free: 1,
  pro: 2,
  vip: 3,
  vip_multi: 4,
  vip_chain: 5
};

export const isVipTierId = (tierId) => {
  const id = (tierId || '').toLowerCase();
  return id === 'vip' || id === 'vip_multi' || id === 'vip_chain';
};

export const getTierTagLabel = (tierId) => {
  const id = (tierId || 'free').toLowerCase();
  if (id === 'vip_chain') return 'VIP CHAIN';
  if (id === 'vip_multi') return 'VIP MULTI';
  if (id === 'vip') return 'VIP SINGLE';
  if (id === 'pro') return 'PRO';
  return 'FREE';
};

export const formatPosSlots = (count) => {
  const n = Number(count ?? 0);
  if (n >= 999999) return 'Unlimited POS Stores';
  if (n <= 0) return '0 (No POS)';
  return n === 1 ? '1 POS Store' : `Up to ${n} POS Stores`;
};

const getTierPalette = (tierId) => {
  const id = (tierId || 'free').toLowerCase();
  if (id === 'vip_chain') {
    return {
      border: '#0F766E',
      accent: '#0F766E',
      titleColor: '#064E3B',
      bannerBg: 'linear-gradient(135deg, #CCFBF1 0%, #99F6E4 100%)',
      pillBg: '#0F766E',
      pillLabel: 'VIP CHAIN 👑',
      shadow: '0 16px 36px -8px rgba(15, 118, 110, 0.22)',
      chipBg: '#CCFBF1',
      mobileBorder: '#0F766E',
      mobileDivider: '#5EEAD4'
    };
  }
  if (id === 'vip_multi') {
    return {
      border: '#0891B2',
      accent: '#0891B2',
      titleColor: '#164E63',
      bannerBg: 'linear-gradient(135deg, #E0F2FE 0%, #BAE6FD 100%)',
      pillBg: '#0891B2',
      pillLabel: 'VIP MULTI 🏪',
      shadow: '0 16px 36px -8px rgba(8, 145, 178, 0.18)',
      chipBg: '#E0F2FE',
      mobileBorder: '#0891B2',
      mobileDivider: '#7DD3FC'
    };
  }
  if (id === 'vip') {
    return {
      border: '#00897B',
      accent: '#00897B',
      titleColor: '#064E3B',
      bannerBg: 'linear-gradient(135deg, #E6FFFA 0%, #B2F5EA 100%)',
      pillBg: '#00897B',
      pillLabel: 'VIP SINGLE 💎',
      shadow: '0 16px 36px -8px rgba(0, 137, 123, 0.16)',
      chipBg: '#E6FFFA',
      mobileBorder: '#219EBC',
      mobileDivider: '#99F6E4'
    };
  }
  if (id === 'pro') {
    return {
      border: '#FB8500',
      accent: '#FB8500',
      titleColor: '#9A3412',
      bannerBg: 'linear-gradient(135deg, #FFF5EB 0%, #FFEDD5 100%)',
      pillBg: '#FB8500',
      pillLabel: 'PRO TIER ⭐',
      shadow: '0 16px 36px -8px rgba(251, 133, 0, 0.16)',
      chipBg: '#FFF3E0',
      mobileBorder: '#FB8500',
      mobileDivider: '#FED7AA'
    };
  }
  return {
    border: '#E2E8F0',
    accent: '#475569',
    titleColor: '#0F172A',
    bannerBg: '#F8FAFC',
    pillBg: '#64748B',
    pillLabel: 'FREE TIER 🎁',
    shadow: '0 6px 20px rgba(0,0,0,0.03)',
    chipBg: '#F1F5F9',
    mobileBorder: '#DDDDDD',
    mobileDivider: '#E5E7EB'
  };
};

export const isPromoActive = (tier) => {
  if (!tier) return false;
  const hasPromo = (tier.discount_percent > 0) || (tier.promo_price !== null && tier.promo_price !== undefined && tier.promo_price !== '') || (tier.trial_days > 0) || Boolean(tier.promo_badge);
  if (!hasPromo) return false;

  const now = new Date().getTime();
  const startMs = tier.promo_start_at ? new Date(tier.promo_start_at).getTime() : 0;
  const endMs = tier.promo_end_at ? new Date(tier.promo_end_at).getTime() : Infinity;

  return now >= startMs && now <= endMs;
};

export const getPromoScheduleStatus = (tier) => {
  if (!tier) return { label: 'No Schedule', status: 'none', color: '#64748B', bg: '#F1F5F9' };
  const hasPromo = (tier.discount_percent > 0) || (tier.promo_price !== null && tier.promo_price !== undefined && tier.promo_price !== '') || (tier.trial_days > 0) || Boolean(tier.promo_badge);
  if (!hasPromo) return { label: 'No Promo Active', status: 'none', color: '#64748B', bg: '#F1F5F9' };

  const now = new Date().getTime();
  const startMs = tier.promo_start_at ? new Date(tier.promo_start_at).getTime() : 0;
  const endMs = tier.promo_end_at ? new Date(tier.promo_end_at).getTime() : Infinity;

  if (now < startMs) {
    const startDate = new Date(tier.promo_start_at).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
    return { label: `Scheduled (Starts ${startDate})`, status: 'scheduled', color: '#D97706', bg: '#FEF3C7' };
  }

  if (now > endMs) {
    const endDate = new Date(tier.promo_end_at).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
    return { label: `Expired on ${endDate}`, status: 'expired', color: '#DC2626', bg: '#FEF2F2' };
  }

  if (tier.promo_end_at) {
    const endDate = new Date(tier.promo_end_at).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
    return { label: `Active (Ends ${endDate})`, status: 'active', color: '#16A34A', bg: '#DCFCE7' };
  }

  return { label: 'Active (No Expiration)', status: 'active', color: '#16A34A', bg: '#DCFCE7' };
};

export const getPromoExpirationNotice = (info) => {
  if (!info) return null;
  const active = isPromoActive(info);
  if (!active) return null;
  if (info.promo_expiry_label && info.promo_expiry_label.trim() !== '') {
    return info.promo_expiry_label.trim();
  }
  if (!info.promo_end_at) return null;
  const endDate = new Date(info.promo_end_at).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
  return `Special offer valid until ${endDate}`;
};

const toDatetimeLocal = (isoStr) => {
  if (!isoStr) return '';
  const date = new Date(isoStr);
  if (isNaN(date.getTime())) return '';
  const pad = (n) => (n < 10 ? '0' + n : n);
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
};

export const mergeTierWithDefaults = (def, fromDb) => {
  if (!fromDb) return { ...def };

  const val = (dbVal, defaultVal) => {
    if (dbVal !== undefined && dbVal !== null && dbVal !== '') return dbVal;
    return defaultVal;
  };

  const result = { ...def };

  if (fromDb.tier_id) result.tier_id = fromDb.tier_id;
  if (fromDb.name) result.name = fromDb.name;
  if (fromDb.price !== undefined && fromDb.price !== null) result.price = Number(fromDb.price);
  if (fromDb.yearly_price !== undefined && fromDb.yearly_price !== null) result.yearly_price = Number(fromDb.yearly_price);
  if (fromDb.discount_percent !== undefined && fromDb.discount_percent !== null) result.discount_percent = Number(fromDb.discount_percent);
  if (fromDb.billing_period) result.billing_period = fromDb.billing_period;
  if (fromDb.trial_days !== undefined && fromDb.trial_days !== null) result.trial_days = Number(fromDb.trial_days);
  if (fromDb.display_order !== undefined && fromDb.display_order !== null) result.display_order = Number(fromDb.display_order);

  result.google_play_product_id = val(fromDb.google_play_product_id, def.google_play_product_id);
  result.play_monthly_plan_id = val(fromDb.play_monthly_plan_id, def.play_monthly_plan_id);
  result.play_yearly_plan_id = val(fromDb.play_yearly_plan_id, def.play_yearly_plan_id);
  result.active_play_offer_id = fromDb.active_play_offer_id !== undefined ? fromDb.active_play_offer_id : def.active_play_offer_id;
  result.last_play_sync_at = fromDb.last_play_sync_at !== undefined ? fromDb.last_play_sync_at : def.last_play_sync_at;

  result.promo_price = fromDb.promo_price !== undefined ? fromDb.promo_price : def.promo_price;
  result.promo_badge = val(fromDb.promo_badge, def.promo_badge);
  result.promo_start_at = fromDb.promo_start_at !== undefined ? fromDb.promo_start_at : def.promo_start_at;
  result.promo_end_at = fromDb.promo_end_at !== undefined ? fromDb.promo_end_at : def.promo_end_at;
  result.promo_expiry_label = fromDb.promo_expiry_label !== undefined ? fromDb.promo_expiry_label : def.promo_expiry_label;
  result.cta_button_text = val(fromDb.cta_button_text, def.cta_button_text);
  result.description = val(fromDb.description, def.description);

  [
    'max_stores', 'max_pos_stores', 'max_items_per_store', 'max_staff_per_store', 'max_categories_per_store',
    'max_ai_parses_per_day', 'max_photo_scans_per_day', 'max_suki_partners',
    'max_presyohan_stores', 'max_internet_searches_per_day'
  ].forEach(key => {
    if (fromDb[key] !== undefined && fromDb[key] !== null) {
      result[key] = Number(fromDb[key]);
    }
  });

  [
    'has_excel_export', 'has_pdf_export', 'has_notes_export',
    'has_price_cloning', 'has_customer_pairing', 'has_priority_support'
  ].forEach(key => {
    if (fromDb[key] !== undefined && fromDb[key] !== null) {
      result[key] = Boolean(fromDb[key]);
    }
  });

  if (Array.isArray(fromDb.merchant_benefits) && fromDb.merchant_benefits.length > 0) {
    result.merchant_benefits = fromDb.merchant_benefits;
  }
  if (Array.isArray(fromDb.customer_benefits) && fromDb.customer_benefits.length > 0) {
    result.customer_benefits = fromDb.customer_benefits;
  }

  return result;
};

const DEFAULT_TIERS = [
  {
    tier_id: 'free',
    name: 'Free Tier',
    price: 0,
    yearly_price: null,
    google_play_product_id: null,
    play_monthly_plan_id: null,
    play_yearly_plan_id: null,
    active_play_offer_id: null,
    last_play_sync_at: null,
    discount_percent: 0,
    promo_price: null,
    promo_badge: 'BASIC PLAN',
    promo_start_at: null,
    promo_end_at: null,
    promo_expiry_label: null,
    cta_button_text: 'CURRENT ACTIVE PLAN',
    billing_period: 'forever',
    trial_days: 0,
    display_order: 1,
    max_stores: 1,
    max_pos_stores: 0,
    max_items_per_store: 100,
    max_staff_per_store: 3,
    max_categories_per_store: 10,
    max_ai_parses_per_day: 3,
    max_photo_scans_per_day: 3,
    max_suki_partners: 5,
    max_presyohan_stores: 5,
    max_internet_searches_per_day: 3,
    has_excel_export: false,
    has_pdf_export: false,
    has_notes_export: true,
    has_price_cloning: false,
    has_customer_pairing: false,
    has_priority_support: false,
    description: 'Ideal for micro sari-sari stores & single vendors (Standard Store only).',
    merchant_benefits: ["1 Store Branch", "3 Staffs / Store", "10 Categories / Store", "100 Items / Store", "3 AI Parses / day", "Convert as Notes"],
    customer_benefits: ["Suking Tindahan Partners: 5 Partners", "Presyohan Store Limit: 5 Stores", "Internet Search Quota: 3 Searches / day"]
  },
  {
    tier_id: 'pro',
    name: 'PRO Tier',
    price: 99,
    yearly_price: 999,
    google_play_product_id: 'presyohan_pro',
    play_monthly_plan_id: 'pro-monthly',
    play_yearly_plan_id: 'pro-yearly',
    active_play_offer_id: null,
    last_play_sync_at: null,
    discount_percent: 0,
    promo_price: null,
    promo_badge: '7 DAYS TRIAL',
    promo_start_at: null,
    promo_end_at: null,
    promo_expiry_label: null,
    cta_button_text: 'UPGRADE TO PRO (₱99/MO)',
    billing_period: 'month',
    trial_days: 7,
    display_order: 2,
    max_stores: 10,
    max_pos_stores: 0,
    max_items_per_store: 500,
    max_staff_per_store: 10,
    max_categories_per_store: 25,
    max_ai_parses_per_day: 10,
    max_photo_scans_per_day: 10,
    max_suki_partners: 15,
    max_presyohan_stores: 15,
    max_internet_searches_per_day: 15,
    has_excel_export: true,
    has_pdf_export: true,
    has_notes_export: true,
    has_price_cloning: true,
    has_customer_pairing: true,
    has_priority_support: false,
    description: 'Ideal for growing single & multi-branch retail stores (Standard Store + Power Tools).',
    merchant_benefits: ["Up to 10 Stores", "10 Staffs / Store", "25 Categories / Store", "500 Items / Store", "10 AI Parses / day", "Unlocked Customer Pairing (suki)", "Convert to PDF", "Convert to Excel", "Price Cloning & Export"],
    customer_benefits: ["Suking Tindahan Partners: 15 Partners", "Presyohan Store Limit: 15 Stores", "Internet Search Quota: 15 Searches / day"]
  },
  {
    tier_id: 'vip',
    name: 'VIP Single',
    price: 299,
    yearly_price: 2990,
    google_play_product_id: 'presyohan_vip',
    play_monthly_plan_id: 'vip-monthly',
    play_yearly_plan_id: 'vip-yearly',
    active_play_offer_id: null,
    last_play_sync_at: null,
    discount_percent: 0,
    promo_price: null,
    promo_badge: '1 POS STORE',
    promo_start_at: null,
    promo_end_at: null,
    promo_expiry_label: null,
    cta_button_text: 'UPGRADE TO VIP SINGLE (₱299/MO)',
    billing_period: 'month',
    trial_days: 0,
    display_order: 3,
    max_stores: 999999,
    max_pos_stores: 1,
    max_items_per_store: 999999,
    max_staff_per_store: 999999,
    max_categories_per_store: 999999,
    max_ai_parses_per_day: 50,
    max_photo_scans_per_day: 50,
    max_suki_partners: 999999,
    max_presyohan_stores: 999999,
    max_internet_searches_per_day: 999999,
    has_excel_export: true,
    has_pdf_export: true,
    has_notes_export: true,
    has_price_cloning: true,
    has_customer_pairing: true,
    has_priority_support: true,
    description: 'Unlocks full POS System (Counter Checkout, Stock, Utang & Reports) for 1 Upgraded Store.',
    merchant_benefits: ["1 Upgraded POS Store", "Full Counter Checkout & E-Receipts", "Live Inventory & Stock Auto-Deduct", "Lista Utang Ledger & Expenses", "Unlimited Stores, Items & Staff", "50 AI Parses / day", "24/7 VIP Priority Support"],
    customer_benefits: ["Unlimited Suking Tindahan Partners", "Unlimited Presyohan Stores", "Unlimited Internet Search Quota"]
  },
  {
    tier_id: 'vip_multi',
    name: 'VIP Multi',
    price: 499,
    yearly_price: 4990,
    google_play_product_id: 'presyohan_vip_multi',
    play_monthly_plan_id: 'vip-multi-monthly',
    play_yearly_plan_id: 'vip-multi-yearly',
    active_play_offer_id: null,
    last_play_sync_at: null,
    discount_percent: 0,
    promo_price: null,
    promo_badge: 'MULTI-BRANCH POS',
    promo_start_at: null,
    promo_end_at: null,
    promo_expiry_label: null,
    cta_button_text: 'UPGRADE TO VIP MULTI (₱499/MO)',
    billing_period: 'month',
    trial_days: 0,
    display_order: 4,
    max_stores: 999999,
    max_pos_stores: 3,
    max_items_per_store: 999999,
    max_staff_per_store: 999999,
    max_categories_per_store: 999999,
    max_ai_parses_per_day: 50,
    max_photo_scans_per_day: 50,
    max_suki_partners: 999999,
    max_presyohan_stores: 999999,
    max_internet_searches_per_day: 999999,
    has_excel_export: true,
    has_pdf_export: true,
    has_notes_export: true,
    has_price_cloning: true,
    has_customer_pairing: true,
    has_priority_support: true,
    description: 'Full POS System for growing multi-branch owners with flexible upgraded store slots.',
    merchant_benefits: ["Up to 3 Upgraded POS Stores", "Full Counter Checkout & E-Receipts", "Live Inventory & Stock Auto-Deduct", "Lista Utang Ledger & Store Expenses", "Unlimited Stores, Items & Staff", "50 AI Parses / day", "Unlimited PDF & Excel Exports", "24/7 VIP Priority Support"],
    customer_benefits: ["Unlimited Suking Tindahan Partners", "Unlimited Presyohan Stores", "Unlimited Internet Search Quota"]
  },
  {
    tier_id: 'vip_chain',
    name: 'VIP Chain',
    price: 899,
    yearly_price: 8990,
    google_play_product_id: 'presyohan_vip_chain',
    play_monthly_plan_id: 'vip-chain-monthly',
    play_yearly_plan_id: 'vip-chain-yearly',
    active_play_offer_id: null,
    last_play_sync_at: null,
    discount_percent: 0,
    promo_price: null,
    promo_badge: 'UNLIMITED POS',
    promo_start_at: null,
    promo_end_at: null,
    promo_expiry_label: null,
    cta_button_text: 'UPGRADE TO VIP CHAIN (₱899/MO)',
    billing_period: 'month',
    trial_days: 0,
    display_order: 5,
    max_stores: 999999,
    max_pos_stores: 999999,
    max_items_per_store: 999999,
    max_staff_per_store: 999999,
    max_categories_per_store: 999999,
    max_ai_parses_per_day: 100,
    max_photo_scans_per_day: 100,
    max_suki_partners: 999999,
    max_presyohan_stores: 999999,
    max_internet_searches_per_day: 999999,
    has_excel_export: true,
    has_pdf_export: true,
    has_notes_export: true,
    has_price_cloning: true,
    has_customer_pairing: true,
    has_priority_support: true,
    description: 'Unlimited Upgraded POS Stores for high-volume chains & enterprise store owners.',
    merchant_benefits: ["Unlimited Upgraded POS Stores", "Upgrade Any Branch Anytime", "Full Counter Checkout & E-Receipts", "Live Inventory & Stock Auto-Deduct", "Lista Utang Ledger & Net Profit Reports", "100 AI Parses / day", "Unlimited PDF & Excel Exports", "24/7 VIP Priority Support"],
    customer_benefits: ["Unlimited Suking Tindahan Partners", "Unlimited Presyohan Stores", "Unlimited Internet Search Quota"]
  }
];

export default function SubscriptionManagement() {
  const [subTab, setSubTab] = useState('config'); // 'config' | 'overrides' | 'usage'
  const [tiers, setTiers] = useState(DEFAULT_TIERS);
  const [loading, setLoading] = useState(true);
  const [editingTier, setEditingTier] = useState(null);
  const [showMobilePreview, setShowMobilePreview] = useState(true);

  // Manual Override State
  const [searchQuery, setSearchQuery] = useState('');
  const [tierFilter, setTierFilter] = useState('all'); // 'all' | 'free' | 'pro' | 'vip' | 'lifetime' | 'active_override'
  const [users, setUsers] = useState([]);
  const [storeMembers, setStoreMembers] = useState([]);
  const [selectedUserForOverride, setSelectedUserForOverride] = useState(null);
  const [isOverrideModalOpen, setIsOverrideModalOpen] = useState(false);
  const [overrideActionLoading, setOverrideActionLoading] = useState(null);
  const [mutating, setMutating] = useState(false);

  // Google Play Price Sync State
  const [syncingPlayPrice, setSyncingPlayPrice] = useState(false);
  const [playMigrateExisting, setPlayMigrateExisting] = useState(false);
  const [playSyncFeedback, setPlaySyncFeedback] = useState(null);

  // Categorized Benefit Management State in Edit Modal
  const [newBenefitCategory, setNewBenefitCategory] = useState('merchant'); // 'merchant' | 'customer'
  const [newBenefitText, setNewBenefitText] = useState('');
  const [benefitTabFilter, setBenefitTabFilter] = useState('all'); // 'all' | 'merchant' | 'customer'

  useEffect(() => {
    setPlaySyncFeedback(null);
    setPlayMigrateExisting(false);
  }, [editingTier?.tier_id]);

  useEffect(() => {
    loadTiersAndData();
  }, []);

  const loadTiersAndData = async () => {
    setLoading(true);
    try {
      // Load Tiers from DB
      const { data: tierData, error: tierErr } = await supabase
        .from('subscription_tiers')
        .select('*');

      if (tierErr) {
        console.warn('Could not load subscription_tiers table, using defaults:', tierErr);
      }

      // Create a map from fetched DB rows by tier_id
      const dbMap = new Map((tierData || []).map(t => [t.tier_id, t]));

      // Merge DB records into DEFAULT_TIERS so ALL 3 TIERS (free, pro, vip) ALWAYS REMAIN PRESENT and intact
      const mergedTiers = DEFAULT_TIERS.map(def => {
        const fromDb = dbMap.get(def.tier_id);
        return mergeTierWithDefaults(def, fromDb);
      });

      // Include any additional custom DB tiers if present
      (tierData || []).forEach(t => {
        if (!mergedTiers.some(m => m.tier_id === t.tier_id)) {
          mergedTiers.push(t);
        }
      });

      // Sort by fixed 5-tier order: free (1), pro (2), vip (3), vip_multi (4), vip_chain (5)
      mergedTiers.sort((a, b) => (TIER_ORDER_MAP[a.tier_id] || (a.display_order ?? 99)) - (TIER_ORDER_MAP[b.tier_id] || (b.display_order ?? 99)));

      setTiers(mergedTiers);

      // Load Users & Store Memberships for overrides console
      const { data: userData } = await supabase.from('app_users').select('*').limit(200);
      setUsers(userData || []);

      const { data: memberData } = await supabase
        .from('store_members')
        .select(`
          store_id,
          user_id,
          role,
          stores (
            id,
            name,
            branch,
            is_pos_upgraded
          )
        `);
      setStoreMembers(memberData || []);

    } catch (err) {
      console.error('Subscription management load error:', err);
    } finally {
      setLoading(false);
    }
  };

  const invokePlayPriceSync = async ({
    tierId,
    monthlyPrice,
    yearlyPrice,
    productId,
    monthlyPlanId,
    yearlyPlanId,
    migrateExisting
  }) => {
    const { data, error: fnErr } = await supabase.functions.invoke('sync-play-store-pricing', {
      body: {
        tierId,
        monthlyPrice,
        yearlyPrice,
        productId,
        monthlyPlanId: monthlyPlanId || undefined,
        yearlyPlanId: yearlyPlanId || undefined,
        migrateExisting: Boolean(migrateExisting)
      }
    });

    if (fnErr) {
      let detailMsg = fnErr.message || 'Edge Function sync failed.';
      try {
        if (fnErr.context && typeof fnErr.context.json === 'function') {
          const errBody = await fnErr.context.json();
          if (errBody?.error) detailMsg = errBody.error;
        } else if (fnErr.context && typeof fnErr.context.text === 'function') {
          const errText = await fnErr.context.text();
          if (errText) detailMsg = errText;
        }
      } catch (_) {}
      throw new Error(detailMsg);
    }
    if (data?.error) {
      throw new Error(data.error);
    }
    return data?.synced_at || data?.syncedAt || new Date().toISOString();
  };

  const handleSaveTier = async (e) => {
    e.preventDefault();
    if (!editingTier) return;
    setMutating(true);
    try {
      const prevTier = tiers.find(t => t.tier_id === editingTier.tier_id);
      const dbPayload = {
        tier_id: editingTier.tier_id,
        name: editingTier.name,
        price: Number(editingTier.price || 0),
        yearly_price:
          editingTier.tier_id === 'free'
            ? null
            : editingTier.yearly_price !== '' && editingTier.yearly_price !== null && editingTier.yearly_price !== undefined
              ? Number(editingTier.yearly_price)
              : null,
        google_play_product_id: editingTier.tier_id === 'free' ? null : (editingTier.google_play_product_id?.trim() || null),
        play_monthly_plan_id: editingTier.tier_id === 'free' ? null : (editingTier.play_monthly_plan_id?.trim() || null),
        play_yearly_plan_id: editingTier.tier_id === 'free' ? null : (editingTier.play_yearly_plan_id?.trim() || null),
        active_play_offer_id: editingTier.tier_id === 'free' ? null : (editingTier.active_play_offer_id?.trim() || null),
        discount_percent: Number(editingTier.discount_percent || 0),
        promo_price: editingTier.promo_price !== undefined ? editingTier.promo_price : null,
        promo_badge: editingTier.promo_badge || null,
        promo_start_at: editingTier.promo_start_at || null,
        promo_end_at: editingTier.promo_end_at || null,
        promo_expiry_label: editingTier.promo_expiry_label || null,
        cta_button_text: editingTier.cta_button_text || null,
        billing_period: editingTier.billing_period || 'month',
        trial_days: Number(editingTier.trial_days || 0),
        display_order: Number(editingTier.display_order || TIER_ORDER_MAP[editingTier.tier_id] || 1),
        max_stores: Number(editingTier.max_stores || 1),
        max_pos_stores: Math.max(0, Number(editingTier.max_pos_stores ?? 0)),
        max_items_per_store: Number(editingTier.max_items_per_store || 100),
        max_staff_per_store: Number(editingTier.max_staff_per_store || 1),
        max_categories_per_store: Number(editingTier.max_categories_per_store || 10),
        max_ai_parses_per_day: Number(editingTier.max_ai_parses_per_day || 3),
        max_photo_scans_per_day: Number(editingTier.max_photo_scans_per_day || 3),
        max_suki_partners: Number(editingTier.max_suki_partners || 5),
        max_presyohan_stores: Number(editingTier.max_presyohan_stores || 5),
        max_internet_searches_per_day: Number(editingTier.max_internet_searches_per_day || 3),
        has_excel_export: Boolean(editingTier.has_excel_export),
        has_pdf_export: Boolean(editingTier.has_pdf_export),
        has_notes_export: Boolean(editingTier.has_notes_export),
        has_price_cloning: Boolean(editingTier.has_price_cloning),
        has_customer_pairing: Boolean(editingTier.has_customer_pairing),
        has_priority_support: Boolean(editingTier.has_priority_support),
        merchant_benefits: editingTier.merchant_benefits || [],
        customer_benefits: editingTier.customer_benefits || [],
        description: editingTier.description || null,
        updated_at: new Date().toISOString()
      };

      const { error } = await supabase
        .from('subscription_tiers')
        .upsert(dbPayload, { onConflict: 'tier_id' });

      if (error) throw error;

      // Auto-sync to Google Play whenever Monthly or Yearly price changed on a paid tier
      let syncedAt = prevTier?.last_play_sync_at || editingTier.last_play_sync_at || null;
      let playSyncWarning = null;
      const priceChanged =
        Number(prevTier?.price ?? 0) !== dbPayload.price ||
        Number(prevTier?.yearly_price ?? 0) !== Number(dbPayload.yearly_price ?? 0);
      const shouldAutoSyncPlay =
        editingTier.tier_id !== 'free' &&
        Boolean(dbPayload.google_play_product_id) &&
        dbPayload.price > 0 &&
        (priceChanged || !syncedAt);

      if (shouldAutoSyncPlay) {
        try {
          syncedAt = await invokePlayPriceSync({
            tierId: editingTier.tier_id,
            monthlyPrice: dbPayload.price,
            yearlyPrice: dbPayload.yearly_price,
            productId: dbPayload.google_play_product_id,
            monthlyPlanId: dbPayload.play_monthly_plan_id,
            yearlyPlanId: dbPayload.play_yearly_plan_id,
            migrateExisting: playMigrateExisting
          });
        } catch (syncErr) {
          console.error('Auto Google Play price sync error:', syncErr);
          playSyncWarning = syncErr.message || 'Could not sync price to Google Play.';
        }
      }

      // Update local state immediately so all 5 tiers stay present without flickering or disappearing
      setTiers(prev => {
        const updated = prev.map(t =>
          t.tier_id === editingTier.tier_id ? { ...t, ...editingTier, last_play_sync_at: syncedAt } : t
        );
        return updated.sort((a, b) => (TIER_ORDER_MAP[a.tier_id] || (a.display_order ?? 99)) - (TIER_ORDER_MAP[b.tier_id] || (b.display_order ?? 99)));
      });

      if (playSyncWarning) {
        setPlaySyncFeedback({ ok: false, text: playSyncWarning });
        alert(`Saved ${editingTier.name} to Supabase, but Google Play price sync failed: ${playSyncWarning}`);
        await loadTiersAndData();
      } else {
        const syncNote = shouldAutoSyncPlay
          ? ` and synced prices to Google Play (Monthly ₱${dbPayload.price}${dbPayload.yearly_price ? `, Yearly ₱${dbPayload.yearly_price}` : ''})`
          : '';
        alert(`Success! Updated ${editingTier.name} subscription parameters${syncNote}.`);
        setEditingTier(null);
        await loadTiersAndData();
      }
    } catch (err) {
      console.error('Failed to update tier:', err);
      alert('Error updating tier: ' + err.message);
    } finally {
      setMutating(false);
    }
  };

  const handleSyncPriceToGooglePlay = async () => {
    if (!editingTier || editingTier.tier_id === 'free') return;

    const monthlyPrice = Number(editingTier.price || 0);
    const yearlyPrice =
      editingTier.yearly_price !== '' && editingTier.yearly_price !== null && editingTier.yearly_price !== undefined
        ? Number(editingTier.yearly_price)
        : null;
    const productId = editingTier.google_play_product_id?.trim();

    if (!productId) {
      setPlaySyncFeedback({ ok: false, text: 'Enter a Google Play Product ID before syncing.' });
      return;
    }
    if (monthlyPrice <= 0) {
      setPlaySyncFeedback({ ok: false, text: 'Monthly Base Price must be greater than 0.' });
      return;
    }

    setSyncingPlayPrice(true);
    setPlaySyncFeedback(null);
    try {
      // Persist the latest price & Play IDs in Supabase first so DB and Play Console stay aligned
      const { error: saveErr } = await supabase
        .from('subscription_tiers')
        .update({
          price: monthlyPrice,
          yearly_price: yearlyPrice,
          google_play_product_id: productId,
          play_monthly_plan_id: editingTier.play_monthly_plan_id?.trim() || null,
          play_yearly_plan_id: editingTier.play_yearly_plan_id?.trim() || null,
          active_play_offer_id: editingTier.active_play_offer_id?.trim() || null,
          updated_at: new Date().toISOString()
        })
        .eq('tier_id', editingTier.tier_id);

      if (saveErr) throw saveErr;

      const syncedAt = await invokePlayPriceSync({
        tierId: editingTier.tier_id,
        monthlyPrice,
        yearlyPrice,
        productId,
        monthlyPlanId: editingTier.play_monthly_plan_id?.trim() || null,
        yearlyPlanId: editingTier.play_yearly_plan_id?.trim() || null,
        migrateExisting: playMigrateExisting
      });
      setEditingTier(prev => (prev ? { ...prev, last_play_sync_at: syncedAt } : prev));
      setTiers(prev =>
        prev.map(t =>
          t.tier_id === editingTier.tier_id
            ? {
                ...t,
                price: monthlyPrice,
                yearly_price: yearlyPrice,
                google_play_product_id: productId,
                play_monthly_plan_id: editingTier.play_monthly_plan_id?.trim() || null,
                play_yearly_plan_id: editingTier.play_yearly_plan_id?.trim() || null,
                active_play_offer_id: editingTier.active_play_offer_id?.trim() || null,
                last_play_sync_at: syncedAt
              }
            : t
        )
      );

      setPlaySyncFeedback({
        ok: true,
        text: `Synced to Google Play (${productId}) — Monthly ₱${monthlyPrice}${yearlyPrice ? `, Yearly ₱${yearlyPrice}` : ''}.`
      });
    } catch (err) {
      console.error('Google Play price sync error:', err);
      setPlaySyncFeedback({
        ok: false,
        text: err.message || 'Could not sync price to Google Play. Check service account setup.'
      });
    } finally {
      setSyncingPlayPrice(false);
    }
  };

  const handleAddBenefit = (side, text) => {
    const benefitText = (text !== undefined && text !== null ? text : newBenefitText).trim();
    if (!benefitText || !editingTier) return;
    const targetKey = side === 'customer' ? 'customer_benefits' : 'merchant_benefits';
    const currentList = editingTier[targetKey] || [];
    if (currentList.includes(benefitText)) return;
    setEditingTier({
      ...editingTier,
      [targetKey]: [...currentList, benefitText]
    });
    if (text === undefined || text === null) {
      setNewBenefitText('');
    }
  };

  const handleRemoveBenefit = (side, index) => {
    if (!editingTier) return;
    const targetKey = side === 'customer' ? 'customer_benefits' : 'merchant_benefits';
    const updated = (editingTier[targetKey] || []).filter((_, i) => i !== index);
    setEditingTier({ ...editingTier, [targetKey]: updated });
  };

  const handleMoveBenefitSide = (fromSide, index) => {
    if (!editingTier) return;
    const fromKey = fromSide === 'customer' ? 'customer_benefits' : 'merchant_benefits';
    const toKey = fromSide === 'customer' ? 'merchant_benefits' : 'customer_benefits';
    const item = (editingTier[fromKey] || [])[index];
    if (!item) return;
    const updatedFrom = (editingTier[fromKey] || []).filter((_, i) => i !== index);
    const updatedTo = [...(editingTier[toKey] || []), item];
    setEditingTier({
      ...editingTier,
      [fromKey]: updatedFrom,
      [toKey]: updatedTo
    });
  };

  const handleReorderBenefit = (side, fromIdx, toIdx) => {
    if (!editingTier) return;
    const targetKey = side === 'customer' ? 'customer_benefits' : 'merchant_benefits';
    const arr = [...(editingTier[targetKey] || [])];
    if (fromIdx < 0 || fromIdx >= arr.length || toIdx < 0 || toIdx >= arr.length) return;
    const [moved] = arr.splice(fromIdx, 1);
    arr.splice(toIdx, 0, moved);
    setEditingTier({ ...editingTier, [targetKey]: arr });
  };

  const handleUpdateBenefitText = (side, index, value) => {
    if (!editingTier) return;
    const targetKey = side === 'customer' ? 'customer_benefits' : 'merchant_benefits';
    const arr = [...(editingTier[targetKey] || [])];
    arr[index] = value;
    setEditingTier({ ...editingTier, [targetKey]: arr });
  };

  const applyPresetDiscount = (pct, badgeLabel) => {
    if (!editingTier) return;
    setEditingTier({
      ...editingTier,
      discount_percent: pct,
      promo_price: null,
      promo_badge: badgeLabel
    });
  };

  const setSchedule7Days = () => {
    if (!editingTier) return;
    const end = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000);
    setEditingTier({
      ...editingTier,
      promo_start_at: editingTier.promo_start_at || new Date().toISOString(),
      promo_end_at: end.toISOString()
    });
  };

  const setSchedule30Days = () => {
    if (!editingTier) return;
    const end = new Date(Date.now() + 30 * 24 * 60 * 60 * 1000);
    setEditingTier({
      ...editingTier,
      promo_start_at: editingTier.promo_start_at || new Date().toISOString(),
      promo_end_at: end.toISOString()
    });
  };

  const setScheduleEndOfMonth = () => {
    if (!editingTier) return;
    const now = new Date();
    const lastDay = new Date(now.getFullYear(), now.getMonth() + 1, 0, 23, 59, 59);
    setEditingTier({
      ...editingTier,
      promo_start_at: editingTier.promo_start_at || new Date().toISOString(),
      promo_end_at: lastDay.toISOString()
    });
  };

  const clearPromoSchedule = () => {
    if (!editingTier) return;
    setEditingTier({
      ...editingTier,
      promo_start_at: null,
      promo_end_at: null
    });
  };

  const renderMobileAppPreview = (tierList, currentEditing) => {
    // Merge live editing tier changes into tier list for live real-time response
    const effectiveTiers = tierList.map(t => {
      if (currentEditing && currentEditing.tier_id === t.tier_id) {
        return currentEditing;
      }
      return t;
    });

    const previewOrder = ['pro', 'vip', 'vip_multi', 'vip_chain', 'free'];
    const orderedPreviewTiers = previewOrder
      .map(id => effectiveTiers.find(t => t.tier_id === id))
      .filter(Boolean);

    const computePrices = (tierObj) => {
      const basePrice = tierObj.price || 0;
      const active = isPromoActive(tierObj);
      if (!active) {
        return {
          finalPrice: basePrice,
          basePrice,
          hasDiscount: false,
          priceFormatted: basePrice % 1 === 0 ? `₱${basePrice}` : `₱${basePrice.toFixed(2)}`,
          isActive: false
        };
      }
      const discPct = tierObj.discount_percent || 0;
      const manualPrice = tierObj.promo_price;
      const autoPrice = discPct > 0 ? basePrice * (1 - discPct / 100) : basePrice;
      const finalPrice = (manualPrice !== null && manualPrice !== undefined && manualPrice !== '') ? parseFloat(manualPrice) : autoPrice;
      const hasDiscount = finalPrice < basePrice;
      const priceFormatted = finalPrice % 1 === 0 ? `₱${finalPrice}` : `₱${finalPrice.toFixed(2)}`;
      return { finalPrice, basePrice, hasDiscount, priceFormatted, isActive: true };
    };

    const getEffectiveMobileBadge = (info) => {
      const active = isPromoActive(info);
      if (!active) {
        if (info.tier_id === 'vip_chain') return 'UNLIMITED POS';
        if (info.tier_id === 'vip_multi') return formatPosSlots(info.max_pos_stores).toUpperCase();
        if (info.tier_id === 'vip') return '1 POS STORE';
        if (info.tier_id === 'pro') return 'STANDARD PLAN';
        return 'BASIC PLAN';
      }
      return info.promo_badge || (info.discount_percent > 0 ? `${info.discount_percent}% OFF` : info.trial_days > 0 ? `${info.trial_days} DAYS TRIAL` : 'SPECIAL OFFER');
    };

    const activeEditId = currentEditing?.tier_id;

    return (
      <div style={{
        width: '350px',
        maxWidth: '100%',
        backgroundColor: '#0F172A',
        borderRadius: '36px',
        padding: '12px',
        boxShadow: '0 25px 60px -15px rgba(0,0,0,0.35), 0 0 0 1px rgba(255,255,255,0.1)',
        fontFamily: '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif',
        boxSizing: 'border-box'
      }}>
        {/* Phone Notch & Speaker Bezel */}
        <div style={{
          display: 'flex',
          justifyContent: 'center',
          marginBottom: '8px',
          position: 'relative'
        }}>
          <div style={{
            width: '90px',
            height: '14px',
            backgroundColor: '#000000',
            borderBottomLeftRadius: '10px',
            borderBottomRightRadius: '10px',
            display: 'flex',
            justifyContent: 'center',
            alignItems: 'center',
            gap: '8px'
          }}>
            <div style={{ width: '28px', height: '3px', backgroundColor: '#334155', borderRadius: '2px' }} />
            <div style={{ width: '6px', height: '6px', backgroundColor: '#1E293B', borderRadius: '50%' }} />
          </div>
        </div>

        {/* Screen Content Wrapper - All 5 Dynamic Tiers */}
        <div style={{
          backgroundColor: '#F4F6F9',
          borderRadius: '26px',
          overflow: 'hidden',
          maxHeight: '580px',
          overflowY: 'auto',
          position: 'relative',
          fontSize: '12px',
          color: '#1F2937'
        }}>
          {/* Android Status Bar */}
          <div style={{
            padding: '6px 14px 2px 14px',
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            fontSize: '10px',
            fontWeight: 700,
            color: '#475569'
          }}>
            <span>14:00</span>
            <div style={{ display: 'flex', gap: '4px', alignItems: 'center' }}>
              <span>📶</span>
              <span>🔋 95%</span>
            </div>
          </div>

          {/* Mobile Header Bar */}
          <div style={{ padding: '8px 12px' }}>
            <div style={{
              backgroundColor: '#FFB703',
              background: 'linear-gradient(90deg, #FFB703 0%, #FB8500 100%)',
              borderRadius: '18px',
              padding: '8px 12px',
              display: 'flex',
              alignItems: 'center',
              color: '#FFFFFF',
              boxShadow: '0 4px 10px rgba(251, 133, 0, 0.2)'
            }}>
              <div style={{ fontSize: '13px', fontWeight: 800, marginRight: '8px' }}>❮</div>
              <div style={{ flex: 1, textAlign: 'center', fontWeight: 800, fontSize: '12px', letterSpacing: '0.2px' }}>
                Subscriptions &amp; Plans
              </div>
            </div>
          </div>

          <div style={{ padding: '0 10px 14px 10px' }}>
            {/* Section Divider */}
            <div style={{ display: 'flex', alignItems: 'center', gap: '6px', margin: '8px 0 12px 0' }}>
              <div style={{ flex: 1, height: '1px', backgroundColor: '#CBD5E1' }} />
              <span style={{ fontSize: '9px', fontWeight: 800, color: '#64748B' }}>Choose Presyohan Plan</span>
              <div style={{ flex: 1, height: '1px', backgroundColor: '#CBD5E1' }} />
            </div>

            {orderedPreviewTiers.map((info) => {
              const pricing = computePrices(info);
              const palette = getTierPalette(info.tier_id);
              const isFree = info.tier_id === 'free';
              const isVipCard = isVipTierId(info.tier_id);
              const isActiveEdit = activeEditId === info.tier_id;
              const posSlots = Number(info.max_pos_stores ?? 0);

              return (
                <div
                  key={info.tier_id}
                  style={{
                    backgroundColor: '#FFFFFF',
                    borderRadius: '14px',
                    padding: '14px',
                    marginBottom: '10px',
                    border: isActiveEdit
                      ? `3px solid ${palette.accent}`
                      : isFree
                      ? '1px solid #DDDDDD'
                      : `2px solid ${palette.mobileBorder}`,
                    boxShadow: isActiveEdit
                      ? `0 0 0 4px ${palette.chipBg}, 0 6px 20px rgba(0,0,0,0.14)`
                      : '0 4px 14px rgba(15, 23, 42, 0.06)',
                    position: 'relative',
                    transition: 'all 0.2s ease'
                  }}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: '6px' }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '7px' }}>
                      {!isFree && (
                        <span style={{ fontSize: '16px' }}>
                          {info.tier_id === 'vip_chain' ? '👑' : info.tier_id === 'vip_multi' ? '🏪' : info.tier_id === 'vip' ? '💎' : '⭐'}
                        </span>
                      )}
                      <div>
                        <div style={{ fontSize: '13.5px', fontWeight: 800, color: isFree ? '#1F2937' : palette.accent }}>
                          {info.name}
                        </div>
                        <div style={{ display: 'flex', alignItems: 'baseline', gap: '4px' }}>
                          <span style={{ fontSize: '16.5px', fontWeight: 800, color: isFree ? '#FB8500' : palette.accent }}>
                            {pricing.priceFormatted}
                          </span>
                          {pricing.hasDiscount && (
                            <span style={{ fontSize: '10px', color: '#94A3B8', textDecoration: 'line-through', fontWeight: 600 }}>
                              ₱{pricing.basePrice}
                            </span>
                          )}
                          <span style={{ fontSize: '9px', color: '#6B7280', fontWeight: 600 }}>
                            / {info.billing_period || (isFree ? 'forever' : 'month')}
                          </span>
                        </div>
                        {getPromoExpirationNotice(info) && (
                          <div style={{ fontSize: '8.5px', fontWeight: 700, color: '#6B7280', marginTop: '3px' }}>
                            {getPromoExpirationNotice(info)}
                          </div>
                        )}
                      </div>
                    </div>

                    <div style={{
                      backgroundColor: palette.chipBg,
                      border: `1px solid ${isFree ? '#CBD5E1' : palette.mobileBorder}`,
                      borderRadius: '10px',
                      padding: '2px 7px',
                      fontSize: '8px',
                      fontWeight: 800,
                      color: isFree ? '#64748B' : palette.accent,
                      whiteSpace: 'nowrap'
                    }}>
                      {getEffectiveMobileBadge(info)}
                    </div>
                  </div>

                  {isVipCard && (
                    <div style={{
                      marginTop: '7px',
                      display: 'inline-flex',
                      alignItems: 'center',
                      gap: '5px',
                      padding: '3px 8px',
                      borderRadius: '8px',
                      backgroundColor: palette.chipBg,
                      color: palette.titleColor,
                      fontSize: '8.5px',
                      fontWeight: 800
                    }}>
                      <span>POS System:</span>
                      <span>{formatPosSlots(posSlots)}</span>
                    </div>
                  )}

                  <div style={{ fontSize: '9px', color: '#4B5563', marginTop: '6px' }}>
                    {info.description}
                  </div>

                  <div style={{ height: '1px', backgroundColor: palette.mobileDivider, margin: '8px 0' }} />

                  <div style={{ fontSize: '8px', fontWeight: 800, color: isFree ? '#475569' : palette.titleColor, textTransform: 'uppercase', marginBottom: '4px' }}>
                    Store &amp; Merchant Features
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '3px', marginBottom: '8px' }}>
                    {(info.merchant_benefits || []).slice(0, 5).map((b, i) => {
                      const cleanText = b.replace(/^[^a-zA-Z0-9]+/, '').trim();
                      return (
                        <div key={i} style={{ display: 'flex', alignItems: 'center', gap: '5px', fontSize: '8.8px', color: isVipCard ? '#064E3B' : '#1F2937', fontWeight: isVipCard ? 600 : 500 }}>
                          <div style={{ width: '10px', height: '10px', borderRadius: '50%', backgroundColor: isFree ? '#6B7280' : palette.mobileBorder, color: '#FFFFFF', display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: '6px', fontWeight: 900, flexShrink: 0 }}>✓</div>
                          <span>{cleanText}</span>
                        </div>
                      );
                    })}
                  </div>

                  <button style={{
                    width: '100%',
                    padding: '8px',
                    backgroundColor: isFree ? 'transparent' : palette.mobileBorder,
                    color: isFree ? '#FB8500' : '#FFFFFF',
                    border: isFree ? '1.5px solid #FB8500' : 'none',
                    borderRadius: '8px',
                    fontWeight: 800,
                    fontSize: '9px',
                    cursor: 'pointer'
                  }}>
                    {info.cta_button_text || (isFree ? 'CURRENT ACTIVE PLAN' : `UPGRADE TO ${info.name.toUpperCase()} (${pricing.priceFormatted}/MO)`)}
                  </button>
                </div>
              );
            })}

          </div>
        </div>
      </div>
    );
  };

  if (loading) {
    return (
      <div style={{ padding: '80px 20px', textAlign: 'center', color: '#64748b' }}>
        <div style={{ fontSize: '2.5rem', marginBottom: '12px', animation: 'spin 2s linear infinite' }}>⚙️</div>
        <div style={{ fontWeight: 700, fontSize: '1.1rem', color: '#0F172A' }}>Loading Subscriptions &amp; Tiers Engine...</div>
        <div style={{ fontSize: '0.85rem', marginTop: '4px' }}>Fetching pricing tiers, quota rules, and active account statistics</div>
      </div>
    );
  }

  // Calculate metrics across all 4 paid tiers (PRO + VIP Single + VIP Multi + VIP Chain)
  const priceByTier = new Map(tiers.map(t => [t.tier_id, Number(t.price || 0)]));
  const proCount = users.filter(u => (u.subscription_tier || '').toLowerCase() === 'pro').length;
  const vipCount = users.filter(u => isVipTierId(u.subscription_tier)).length;
  const estimatedMRR = users.reduce((sum, u) => {
    const tid = (u.subscription_tier || 'free').toLowerCase();
    if (tid === 'free') return sum;
    return sum + (priceByTier.get(tid) || 0);
  }, 0);

  return (
    <div style={{ fontFamily: "'Outfit', sans-serif" }}>
      {/* Header Banner */}
      <div style={{ 
        display: 'flex', 
        justify: 'space-between', 
        alignItems: 'center', 
        marginBottom: '24px',
        flexWrap: 'wrap',
        gap: '16px'
      }}>
        <div>
          <h2 style={{ margin: 0, fontSize: '1.6rem', fontWeight: 800, color: '#0F172A', letterSpacing: '-0.5px' }}>
            Subscriptions &amp; Tiers Control Center
          </h2>
          <p style={{ margin: '4px 0 0 0', color: '#64748B', fontSize: '0.9rem' }}>
            Manage pricing tiers, capacity caps, feature flags, and grant merchant subscription overrides.
          </p>
        </div>

        {/* Quick Stat Pill */}
        <div style={{ 
          display: 'flex', 
          alignItems: 'center', 
          gap: '16px',
          backgroundColor: '#FFFFFF',
          padding: '10px 20px',
          borderRadius: '16px',
          boxShadow: '0 4px 14px rgba(0,0,0,0.03)',
          border: '1px solid rgba(0,0,0,0.04)'
        }}>
          <div>
            <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748B', textTransform: 'uppercase' }}>Est. MRR</div>
            <div style={{ fontSize: '1.25rem', fontWeight: 800, color: '#00897B' }}>₱{estimatedMRR.toLocaleString()}</div>
          </div>
          <div style={{ width: '1dp', height: '28dp', backgroundColor: '#E2E8F0' }} />
          <div>
            <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748B', textTransform: 'uppercase' }}>Active Paid</div>
            <div style={{ fontSize: '1.25rem', fontWeight: 800, color: '#FB8500' }}>{proCount + vipCount} Accounts</div>
          </div>
        </div>
      </div>

      {/* Sleek Sub-Tab Navigation Bar & Mobile Preview Toggle */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '24px', flexWrap: 'wrap', gap: '16px' }}>
        <div style={{ 
          display: 'inline-flex', 
          gap: '6px', 
          backgroundColor: '#F1F5F9', 
          padding: '6px', 
          borderRadius: '16px', 
          boxShadow: 'inset 0 2px 4px rgba(0,0,0,0.02)'
        }}>
          <button
            className={`admin-menu-item ${subTab === 'config' ? 'active' : ''}`}
            onClick={() => setSubTab('config')}
            style={{
              padding: '10px 22px',
              borderRadius: '12px',
              fontWeight: 700,
              fontSize: '0.9rem',
              backgroundColor: subTab === 'config' ? '#FFFFFF' : 'transparent',
              color: subTab === 'config' ? '#0F172A' : '#64748B',
              boxShadow: subTab === 'config' ? '0 4px 14px rgba(0,0,0,0.06)' : 'none',
              transition: 'all 0.2s ease',
              border: 'none',
              cursor: 'pointer'
            }}
          >
            ⚙️ Plan Tier Config
          </button>

          <button
            className={`admin-menu-item ${subTab === 'overrides' ? 'active' : ''}`}
            onClick={() => setSubTab('overrides')}
            style={{
              padding: '10px 22px',
              borderRadius: '12px',
              fontWeight: 700,
              fontSize: '0.9rem',
              backgroundColor: subTab === 'overrides' ? '#FFFFFF' : 'transparent',
              color: subTab === 'overrides' ? '#0F172A' : '#64748B',
              boxShadow: subTab === 'overrides' ? '0 4px 14px rgba(0,0,0,0.06)' : 'none',
              transition: 'all 0.2s ease',
              border: 'none',
              cursor: 'pointer'
            }}
          >
            👑 Manual Tier Overrides
          </button>

          <button
            className={`admin-menu-item ${subTab === 'usage' ? 'active' : ''}`}
            onClick={() => setSubTab('usage')}
            style={{
              padding: '10px 22px',
              borderRadius: '12px',
              fontWeight: 700,
              fontSize: '0.9rem',
              backgroundColor: subTab === 'usage' ? '#FFFFFF' : 'transparent',
              color: subTab === 'usage' ? '#0F172A' : '#64748B',
              boxShadow: subTab === 'usage' ? '0 4px 14px rgba(0,0,0,0.06)' : 'none',
              transition: 'all 0.2s ease',
              border: 'none',
              cursor: 'pointer'
            }}
          >
            📊 Quotas &amp; Analytics
          </button>
        </div>

        {subTab === 'config' && (
          <button
            onClick={() => setShowMobilePreview(!showMobilePreview)}
            style={{
              padding: '10px 18px',
              borderRadius: '14px',
              fontWeight: 700,
              fontSize: '0.85rem',
              backgroundColor: showMobilePreview ? '#EFF6FF' : '#FFFFFF',
              color: showMobilePreview ? '#2563EB' : '#475569',
              border: showMobilePreview ? '1.5px solid #60A5FA' : '1px solid #E2E8F0',
              boxShadow: '0 2px 8px rgba(0,0,0,0.03)',
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
              gap: '8px'
            }}
          >
            📱 {showMobilePreview ? 'Hide Mobile Live Preview' : 'Show Mobile Live Preview'}
          </button>
        )}
      </div>

      {/* TAB 1: PLAN CONFIGURATION */}
      {subTab === 'config' && (
        <div style={{ display: 'flex', gap: '28px', alignItems: 'flex-start', flexWrap: 'wrap' }}>
          {/* Main Tier Cards Grid */}
          <div style={{ flex: 1, minWidth: '320px' }}>
            <div style={{ 
              display: 'grid', 
              gridTemplateColumns: 'repeat(auto-fit, minmax(310px, 1fr))', 
              gap: '24px' 
            }}>
              {tiers.map((tier) => {
                const palette = getTierPalette(tier.tier_id);
                const isVip = isVipTierId(tier.tier_id);
                const isPro = tier.tier_id === 'pro';
                const posSlots = Number(tier.max_pos_stores ?? 0);

                return (
                  <div 
                    key={tier.tier_id} 
                    className="admin-card" 
                    style={{ 
                      padding: '0', 
                      overflow: 'hidden',
                      border: `2px solid ${palette.border}`,
                      boxShadow: palette.shadow,
                      borderRadius: '24px',
                      transition: 'transform 0.25s ease, box-shadow 0.25s ease',
                      position: 'relative'
                    }}
                  >
                    {/* Card Top Accent Banner */}
                    <div style={{
                      padding: '24px 20px 20px 20px',
                      background: palette.bannerBg,
                      borderBottom: '1px solid rgba(0,0,0,0.06)'
                    }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '10px', gap: '8px' }}>
                        <span style={{ 
                          fontSize: '0.75rem', 
                          fontWeight: 800, 
                          letterSpacing: '0.5px',
                          textTransform: 'uppercase',
                          padding: '4px 10px',
                          borderRadius: '16px',
                          backgroundColor: palette.pillBg,
                          color: '#FFFFFF',
                          boxShadow: isVip || isPro ? '0 4px 10px rgba(0,0,0,0.16)' : 'none'
                        }}>
                          {palette.pillLabel}
                        </span>

                        {(() => {
                          const status = getPromoScheduleStatus(tier);
                          const active = isPromoActive(tier);
                          const badgeLabel = active 
                            ? (tier.promo_badge || (tier.discount_percent > 0 ? `${tier.discount_percent}% OFF` : tier.trial_days > 0 ? `${tier.trial_days}-Day Trial` : 'Active Promo'))
                            : (status.status === 'scheduled' ? status.label : status.status === 'expired' ? 'Expired Promo' : 'Standard Rates');
                          
                          return (
                            <span style={{ 
                              fontSize: '0.75rem', 
                              color: status.color, 
                              fontWeight: 800, 
                              backgroundColor: status.bg, 
                              padding: '4px 10px', 
                              borderRadius: '12px',
                              border: `1px solid ${status.color}`
                            }}>
                              {badgeLabel}
                            </span>
                          );
                        })()}
                      </div>

                      <h3 style={{ margin: '0 0 4px 0', fontSize: '1.35rem', fontWeight: 800, color: palette.titleColor }}>
                        {tier.name}
                      </h3>

                      <div style={{ display: 'flex', alignItems: 'baseline', gap: '6px', marginTop: '8px' }}>
                        {(() => {
                          const basePrice = tier.price || 0;
                          const discPct = tier.discount_percent || 0;
                          const manualPrice = tier.promo_price;
                          const autoPrice = discPct > 0 ? basePrice * (1 - discPct / 100) : basePrice;
                          const finalPrice = (manualPrice !== null && manualPrice !== undefined && manualPrice !== '') ? parseFloat(manualPrice) : autoPrice;
                          const hasDiscount = finalPrice < basePrice;

                          return (
                            <>
                              <span style={{ fontSize: '2.2rem', fontWeight: 900, color: palette.accent, lineHeight: 1 }}>
                                ₱{finalPrice % 1 === 0 ? finalPrice : finalPrice.toFixed(2)}
                              </span>
                              {hasDiscount && (
                                <span style={{ fontSize: '1.1rem', color: '#94A3B8', textDecoration: 'line-through', fontWeight: 600 }}>
                                  ₱{basePrice}
                                </span>
                              )}
                              <span style={{ fontSize: '0.85rem', color: '#64748B', fontWeight: 600 }}>
                                / {tier.billing_period}
                              </span>
                            </>
                          );
                        })()}
                      </div>

                      {getPromoExpirationNotice(tier) && (
                        <div style={{ fontSize: '0.8rem', fontWeight: 700, color: '#6B7280', marginTop: '6px' }}>
                          {getPromoExpirationNotice(tier)}
                        </div>
                      )}
                    </div>

                    {/* Limits & Feature List Body */}
                    <div style={{ padding: '20px' }}>
                      {/* Highlighted Upgraded POS Store Slots Strip */}
                      <div style={{
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'space-between',
                        backgroundColor: posSlots > 0 ? palette.chipBg : '#F8FAFC',
                        border: posSlots > 0 ? `1.5px solid ${palette.border}` : '1px solid #E2E8F0',
                        borderRadius: '14px',
                        padding: '10px 14px',
                        marginBottom: '14px'
                      }}>
                        <div>
                          <div style={{ fontSize: '0.68rem', fontWeight: 800, color: posSlots > 0 ? palette.titleColor : '#64748B', textTransform: 'uppercase', letterSpacing: '0.5px' }}>
                            Upgraded POS Stores Allowed
                          </div>
                          <div style={{ fontSize: '0.98rem', fontWeight: 900, color: posSlots > 0 ? palette.accent : '#64748B', marginTop: '2px' }}>
                            {formatPosSlots(posSlots)}
                          </div>
                        </div>
                        <span style={{
                          fontSize: '0.68rem',
                          fontWeight: 800,
                          padding: '3px 8px',
                          borderRadius: '8px',
                          backgroundColor: posSlots > 0 ? palette.pillBg : '#E2E8F0',
                          color: posSlots > 0 ? '#FFFFFF' : '#475569'
                        }}>
                          {posSlots >= 999999 ? 'AUTO-ALL' : posSlots > 0 ? 'EDITABLE' : 'STANDARD'}
                        </span>
                      </div>

                      <div style={{ fontSize: '0.72rem', fontWeight: 800, color: '#94A3B8', textTransform: 'uppercase', letterSpacing: '0.5px', marginBottom: '10px' }}>
                        Capacity Caps &amp; Limits
                      </div>

                      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '8px', marginBottom: '16px' }}>
                        <div style={{ backgroundColor: '#F8FAFC', padding: '10px', borderRadius: '12px', border: '1px solid #F1F5F9' }}>
                          <div style={{ fontSize: '0.7rem', color: '#64748B', fontWeight: 700 }}>STORES</div>
                          <div style={{ fontSize: '0.95rem', fontWeight: 800, color: '#0F172A', marginTop: '2px' }}>
                            {tier.max_stores > 999 ? 'Unlimited ∞' : `${tier.max_stores}`}
                          </div>
                        </div>

                        <div style={{ backgroundColor: '#F8FAFC', padding: '10px', borderRadius: '12px', border: '1px solid #F1F5F9' }}>
                          <div style={{ fontSize: '0.7rem', color: '#64748B', fontWeight: 700 }}>ITEMS / STORE</div>
                          <div style={{ fontSize: '0.95rem', fontWeight: 800, color: '#0F172A', marginTop: '2px' }}>
                            {tier.max_items_per_store > 9999 ? 'Unlimited ∞' : `${tier.max_items_per_store}`}
                          </div>
                        </div>

                        <div style={{ backgroundColor: '#F8FAFC', padding: '10px', borderRadius: '12px', border: '1px solid #F1F5F9' }}>
                          <div style={{ fontSize: '0.7rem', color: '#64748B', fontWeight: 700 }}>STAFF / STORE</div>
                          <div style={{ fontSize: '0.95rem', fontWeight: 800, color: '#0F172A', marginTop: '2px' }}>
                            {tier.max_staff_per_store > 9999 ? 'Unlimited ∞' : `${tier.max_staff_per_store}`}
                          </div>
                        </div>

                        <div style={{ backgroundColor: '#F8FAFC', padding: '10px', borderRadius: '12px', border: '1px solid #F1F5F9' }}>
                          <div style={{ fontSize: '0.7rem', color: '#64748B', fontWeight: 700 }}>DAILY AI PARSES</div>
                          <div style={{ fontSize: '0.95rem', fontWeight: 800, color: '#0F172A', marginTop: '2px' }}>
                            {tier.max_ai_parses_per_day} / day
                          </div>
                        </div>
                      </div>

                      {/* Categorized Features Preview */}
                      <div style={{ marginBottom: '14px' }}>
                        <div style={{ fontSize: '0.72rem', fontWeight: 800, color: palette.accent, textTransform: 'uppercase', letterSpacing: '0.5px', marginBottom: '6px' }}>
                          🏬 Store &amp; Merchant Features ({(tier.merchant_benefits || []).length})
                        </div>
                        <div style={{ display: 'flex', flexDirection: 'column', gap: '5px' }}>
                          {(tier.merchant_benefits || []).slice(0, 4).map((b, i) => (
                            <div key={i} style={{ display: 'flex', alignItems: 'center', gap: '6px', fontSize: '0.78rem', color: '#334155', fontWeight: 500 }}>
                              <span style={{ color: palette.accent, fontWeight: 800, flexShrink: 0 }}>✓</span>
                              <span>{b}</span>
                            </div>
                          ))}
                          {(tier.merchant_benefits || []).length > 4 && (
                            <div style={{ fontSize: '0.72rem', color: '#94A3B8', fontWeight: 700, paddingLeft: '14px' }}>
                              + {(tier.merchant_benefits || []).length - 4} more merchant features
                            </div>
                          )}
                        </div>
                      </div>

                      <div style={{ marginBottom: '16px' }}>
                        <div style={{ fontSize: '0.72rem', fontWeight: 800, color: palette.accent, textTransform: 'uppercase', letterSpacing: '0.5px', marginBottom: '6px' }}>
                          🤝 Customer &amp; Suki Features ({(tier.customer_benefits || []).length})
                        </div>
                        <div style={{ display: 'flex', flexDirection: 'column', gap: '5px' }}>
                          {(tier.customer_benefits || []).slice(0, 3).map((b, i) => (
                            <div key={i} style={{ display: 'flex', alignItems: 'center', gap: '6px', fontSize: '0.78rem', color: '#334155', fontWeight: 500 }}>
                              <span style={{ color: palette.accent, fontWeight: 800, flexShrink: 0 }}>✓</span>
                              <span>{b}</span>
                            </div>
                          ))}
                          {(tier.customer_benefits || []).length > 3 && (
                            <div style={{ fontSize: '0.72rem', color: '#94A3B8', fontWeight: 700, paddingLeft: '14px' }}>
                              + {(tier.customer_benefits || []).length - 3} more suki features
                            </div>
                          )}
                        </div>
                      </div>

                      <button
                        className="admin-btn-action"
                        style={{ 
                          width: '100%', 
                          padding: '12px', 
                          backgroundColor: palette.pillBg, 
                          color: '#FFFFFF', 
                          borderRadius: '12px',
                          fontWeight: 800,
                          fontSize: '0.85rem',
                          border: 'none',
                          cursor: 'pointer',
                          boxShadow: '0 6px 16px rgba(15, 23, 42, 0.14)',
                          transition: 'all 0.2s ease'
                        }}
                        onClick={() => setEditingTier({ ...tier })}
                      >
                        ✏️ Edit Plan Parameters &amp; POS Slots
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>

          {/* Right Side: Interactive Mobile App Phone Screen Preview */}
          {showMobilePreview && !editingTier && (
            <div style={{ position: 'sticky', top: '20px' }}>
              <div style={{ fontSize: '0.8rem', fontWeight: 800, color: '#64748B', textTransform: 'uppercase', letterSpacing: '0.5px', marginBottom: '8px', textAlign: 'center' }}>
                📱 Mobile App Live Preview
              </div>
              {renderMobileAppPreview(tiers, null)}
            </div>
          )}

          {/* ⚡ 10X UX UPGRADED EDIT TIER MODAL WITH REAL-TIME LIVE MOBILE PREVIEW */}
          {editingTier && (
            <div style={{ 
              position: 'fixed', 
              top: 0, 
              left: 0, 
              right: 0, 
              bottom: 0, 
              backgroundColor: 'rgba(15, 23, 42, 0.8)', 
              backdropFilter: 'blur(12px)',
              display: 'flex', 
              alignItems: 'center', 
              justifyContent: 'center', 
              zIndex: 1000,
              padding: '24px'
            }}>
              <div style={{ 
                backgroundColor: '#FFFFFF', 
                borderRadius: '28px', 
                width: '1150px', 
                maxWidth: '96vw', 
                maxHeight: '92vh', 
                boxShadow: '0 30px 70px -15px rgba(0,0,0,0.4)',
                display: 'flex',
                flexDirection: 'column',
                overflow: 'hidden'
              }}>
                {/* Modal Top Header Bar */}
                <div style={{
                  padding: '20px 28px',
                  borderBottom: '1px solid #E2E8F0',
                  display: 'flex',
                  justify: 'space-between',
                  alignItems: 'center',
                  backgroundColor: '#F8FAFC'
                }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '12px' }}>
                    <span style={{ 
                      fontSize: '0.78rem', 
                      fontWeight: 800, 
                      padding: '5px 12px', 
                      borderRadius: '16px', 
                      backgroundColor: getTierPalette(editingTier.tier_id).pillBg, 
                      color: '#FFFFFF' 
                    }}>
                      {getTierPalette(editingTier.tier_id).pillLabel}
                    </span>
                    <div>
                      <h3 style={{ margin: 0, fontSize: '1.3rem', color: '#0F172A', fontWeight: 800 }}>
                        Editing Plan Tier: <span style={{ color: getTierPalette(editingTier.tier_id).accent }}>{editingTier.name}</span>
                      </h3>
                      <div style={{ fontSize: '0.8rem', color: '#64748B', marginTop: '1px' }}>
                        Changes instantly update the mobile app live cards, POS store slots &amp; Supabase database.
                      </div>
                    </div>
                  </div>

                  <button 
                    onClick={() => setEditingTier(null)}
                    style={{ background: '#E2E8F0', border: 'none', width: '36px', height: '36px', borderRadius: '50%', fontSize: '1.1rem', cursor: 'pointer', color: '#475569', display: 'flex', alignItems: 'center', justifyContent: 'center', transition: 'all 0.2s ease' }}
                  >
                    ✕
                  </button>
                </div>

                {/* Modal Body: 2-Column Split View */}
                <div style={{ display: 'flex', flex: 1, overflow: 'hidden' }}>
                  {/* Left Column: Form Controls with Smooth Scroll */}
                  <div style={{ flex: 1, padding: '24px 28px', overflowY: 'auto', maxHeight: 'calc(92vh - 140px)' }}>
                    {/* ⚡ Modal Sub-Section Navigation Jump Bar */}
                    <div style={{
                      display: 'flex',
                      gap: '8px',
                      marginBottom: '18px',
                      padding: '6px',
                      backgroundColor: '#F1F5F9',
                      borderRadius: '16px',
                      overflowX: 'auto'
                    }}>
                      <a 
                        href="#modal-sec-pricing" 
                        style={{
                          padding: '8px 14px',
                          borderRadius: '12px',
                          fontSize: '0.78rem',
                          fontWeight: 800,
                          backgroundColor: '#FFFFFF',
                          color: '#0F172A',
                          textDecoration: 'none',
                          boxShadow: '0 2px 6px rgba(0,0,0,0.04)',
                          whiteSpace: 'nowrap'
                        }}
                      >
                        💳 Pricing &amp; Promos
                      </a>
                      <a 
                        href="#modal-sec-quotas" 
                        style={{
                          padding: '8px 14px',
                          borderRadius: '12px',
                          fontSize: '0.78rem',
                          fontWeight: 700,
                          backgroundColor: 'transparent',
                          color: '#64748B',
                          textDecoration: 'none',
                          whiteSpace: 'nowrap'
                        }}
                      >
                        🏢 Limits &amp; Quotas
                      </a>
                      <a 
                        href="#modal-sec-features" 
                        style={{
                          padding: '8px 14px',
                          borderRadius: '12px',
                          fontSize: '0.78rem',
                          fontWeight: 700,
                          backgroundColor: 'transparent',
                          color: '#64748B',
                          textDecoration: 'none',
                          whiteSpace: 'nowrap'
                        }}
                      >
                        ⚡ Feature Flags
                      </a>
                      <a 
                        href="#modal-sec-benefits" 
                        style={{
                          padding: '8px 14px',
                          borderRadius: '12px',
                          fontSize: '0.78rem',
                          fontWeight: 700,
                          backgroundColor: 'transparent',
                          color: '#64748B',
                          textDecoration: 'none',
                          whiteSpace: 'nowrap'
                        }}
                      >
                        📋 Benefit Bullets
                      </a>
                    </div>

                    {/* ⚡ 1-Click Quick Promo Presets Bar */}
                    <div style={{ 
                      background: 'linear-gradient(135deg, #FFF7ED 0%, #FFEDD5 100%)', 
                      padding: '16px 20px', 
                      borderRadius: '20px', 
                      marginBottom: '20px', 
                      border: '1.5px solid #FED7AA',
                      boxShadow: '0 4px 14px rgba(251, 133, 0, 0.06)'
                    }}>
                      <div style={{ fontSize: '0.75rem', fontWeight: 800, color: '#C2410C', textTransform: 'uppercase', letterSpacing: '0.5px', marginBottom: '10px', display: 'flex', alignItems: 'center', gap: '6px' }}>
                        <span>⚡ 1-Click Quick Promo Presets</span>
                      </div>
                      <div style={{ display: 'flex', gap: '8px', flexWrap: 'wrap' }}>
                        <button
                          type="button"
                          onClick={() => applyPresetDiscount(10, '10% OFF')}
                          style={{ padding: '7px 14px', borderRadius: '12px', backgroundColor: '#FFFFFF', border: '1.5px solid #FDBA74', color: '#EA580C', fontWeight: 800, fontSize: '0.78rem', cursor: 'pointer', boxShadow: '0 2px 6px rgba(0,0,0,0.03)', transition: 'all 0.15s ease' }}
                        >
                          ⚡ 10% OFF
                        </button>
                        <button
                          type="button"
                          onClick={() => applyPresetDiscount(20, 'SAVE 20%')}
                          style={{ padding: '7px 14px', borderRadius: '12px', backgroundColor: '#FFFFFF', border: '1.5px solid #FDBA74', color: '#EA580C', fontWeight: 800, fontSize: '0.78rem', cursor: 'pointer', boxShadow: '0 2px 6px rgba(0,0,0,0.03)', transition: 'all 0.15s ease' }}
                        >
                          ⚡ 20% OFF
                        </button>
                        <button
                          type="button"
                          onClick={() => applyPresetDiscount(50, '50% OFF PROMO')}
                          style={{ padding: '7px 14px', borderRadius: '12px', backgroundColor: '#FFFFFF', border: '1.5px solid #FDBA74', color: '#EA580C', fontWeight: 900, fontSize: '0.78rem', cursor: 'pointer', boxShadow: '0 2px 6px rgba(0,0,0,0.03)', transition: 'all 0.15s ease' }}
                        >
                          🔥 50% OFF
                        </button>
                        <button
                          type="button"
                          onClick={() => setEditingTier({ ...editingTier, trial_days: 7, promo_badge: '7 DAYS FREE TRIAL' })}
                          style={{ padding: '7px 14px', borderRadius: '12px', backgroundColor: '#FFFFFF', border: '1.5px solid #FDBA74', color: '#D97706', fontWeight: 800, fontSize: '0.78rem', cursor: 'pointer', boxShadow: '0 2px 6px rgba(0,0,0,0.03)', transition: 'all 0.15s ease' }}
                        >
                          🎁 7-Day Free Trial
                        </button>
                        <button
                          type="button"
                          onClick={() => setEditingTier({ ...editingTier, discount_percent: 0, promo_price: null, promo_badge: '' })}
                          style={{ padding: '7px 14px', borderRadius: '12px', backgroundColor: '#FEF2F2', border: '1.5px solid #FCA5A5', color: '#DC2626', fontWeight: 800, fontSize: '0.78rem', cursor: 'pointer', transition: 'all 0.15s ease' }}
                        >
                          🔄 Clear Promo
                        </button>
                      </div>
                    </div>

                    <form id="tierEditForm" onSubmit={handleSaveTier}>
                      {/* Section 1: 💰 10X UX PRICING & HYBRID PROMO ENGINE */}
                      <div 
                        id="modal-sec-pricing"
                        style={{ 
                          backgroundColor: '#FFFFFF', 
                          padding: '24px', 
                          borderRadius: '24px', 
                          marginBottom: '24px', 
                          border: '1.5px solid #E2E8F0',
                          boxShadow: '0 8px 24px rgba(0,0,0,0.04)'
                        }}
                      >
                        <div style={{ 
                          display: 'flex', 
                          justify: 'space-between', 
                          alignItems: 'center', 
                          marginBottom: '20px',
                          paddingBottom: '14px',
                          borderBottom: '1px solid #F1F5F9'
                        }}>
                          <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                            <div style={{ width: '38px', height: '38px', borderRadius: '12px', background: 'linear-gradient(135deg, #FFF7ED 0%, #FFEDD5 100%)', display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: '1.2rem', border: '1px solid #FED7AA' }}>
                              💰
                            </div>
                            <div>
                              <div style={{ fontSize: '1rem', fontWeight: 900, color: '#0F172A', letterSpacing: '-0.3px' }}>
                                Pricing &amp; Hybrid Promo Engine
                              </div>
                              <div style={{ fontSize: '0.78rem', color: '#64748B', marginTop: '1px' }}>
                                Manage original base rates, percentage discounts, manual price overrides, and promo CTA labels.
                              </div>
                            </div>
                          </div>

                          <span style={{ fontSize: '0.75rem', color: '#00897B', fontWeight: 800, backgroundColor: '#E6FFFA', padding: '6px 12px', borderRadius: '14px', border: '1px solid #B2F5EA' }}>
                            Billing: {editingTier.billing_period || 'month'}
                          </span>
                        </div>

                        {/* Sub-Card 1: Base Pricing & Trial */}
                        <div style={{ 
                          backgroundColor: '#F8FAFC', 
                          padding: '18px', 
                          borderRadius: '18px', 
                          marginBottom: '16px', 
                          border: '1.5px solid #E2E8F0'
                        }}>
                          <div style={{ fontSize: '0.75rem', fontWeight: 800, color: '#475569', marginBottom: '12px', textTransform: 'uppercase', letterSpacing: '0.5px', display: 'flex', alignItems: 'center', gap: '6px' }}>
                            <span>🏷️ Base Pricing &amp; Trial Duration</span>
                          </div>

                          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '16px' }}>
                            <div>
                              <label style={{ fontSize: '0.8rem', fontWeight: 700, color: '#1E293B', display: 'block', marginBottom: '6px' }}>
                                Original Base Price (₱)
                              </label>
                              <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
                                <div style={{ position: 'absolute', left: '12px', fontWeight: 900, color: '#64748B', fontSize: '1rem', pointerEvents: 'none' }}>₱</div>
                                <input
                                  type="number"
                                  className="admin-search-input"
                                  style={{ 
                                    width: '100%', 
                                    paddingLeft: '32px', 
                                    fontWeight: 800, 
                                    fontSize: '1.1rem', 
                                    color: '#0F172A', 
                                    backgroundColor: '#FFFFFF', 
                                    border: '1.5px solid #CBD5E1', 
                                    borderRadius: '12px',
                                    height: '44px'
                                  }}
                                  value={editingTier.price}
                                  onChange={(e) => setEditingTier({ ...editingTier, price: parseFloat(e.target.value) || 0 })}
                                />
                              </div>
                            </div>

                            <div>
                              <label style={{ fontSize: '0.8rem', fontWeight: 700, color: '#1E293B', display: 'block', marginBottom: '6px' }}>
                                Trial Duration (Days)
                              </label>
                              <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
                                <input
                                  type="number"
                                  className="admin-search-input"
                                  style={{ 
                                    width: '100%', 
                                    paddingRight: '56px', 
                                    fontWeight: 800, 
                                    fontSize: '1.05rem', 
                                    color: '#0F172A', 
                                    backgroundColor: '#FFFFFF', 
                                    border: '1.5px solid #CBD5E1', 
                                    borderRadius: '12px',
                                    height: '44px'
                                  }}
                                  value={editingTier.trial_days}
                                  onChange={(e) => setEditingTier({ ...editingTier, trial_days: parseInt(e.target.value, 10) || 0 })}
                                />
                                <span style={{ position: 'absolute', right: '14px', fontWeight: 800, color: '#94A3B8', fontSize: '0.78rem', pointerEvents: 'none' }}>Days</span>
                              </div>
                            </div>
                          </div>
                        </div>

                        {/* Sub-Card 1B: Google Play Billing & Auto-Price Sync */}
                        {editingTier.tier_id !== 'free' && (
                          <div style={{
                            background: 'linear-gradient(135deg, #F0FDFA 0%, #FFFBEB 100%)',
                            padding: '18px',
                            borderRadius: '18px',
                            border: '1.5px solid #99F6E4',
                            marginBottom: '16px'
                          }}>
                            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '12px', flexWrap: 'wrap', gap: '8px' }}>
                              <div style={{ fontSize: '0.78rem', fontWeight: 800, color: '#0F766E', textTransform: 'uppercase', letterSpacing: '0.5px' }}>
                                Google Play Billing &amp; Auto-Price Sync
                              </div>
                              <span style={{
                                fontSize: '0.72rem',
                                fontWeight: 700,
                                color: '#475569',
                                backgroundColor: '#FFFFFF',
                                border: '1px solid #CBD5E1',
                                padding: '3px 10px',
                                borderRadius: '10px'
                              }}>
                                {editingTier.last_play_sync_at
                                  ? `Last synced: ${new Date(editingTier.last_play_sync_at).toLocaleString('en-US', { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' })}`
                                  : 'Not synced to Google Play yet'}
                              </span>
                            </div>

                            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px', marginBottom: '12px' }}>
                              <div>
                                <label style={{ fontSize: '0.78rem', fontWeight: 700, color: '#0F766E', display: 'block', marginBottom: '5px' }}>
                                  Yearly Price (PHP)
                                </label>
                                <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
                                  <span style={{ position: 'absolute', left: '12px', fontWeight: 900, color: '#0F766E', fontSize: '0.95rem', pointerEvents: 'none' }}>₱</span>
                                  <input
                                    type="number"
                                    className="admin-search-input"
                                    placeholder="e.g. 2990"
                                    style={{
                                      width: '100%',
                                      paddingLeft: '30px',
                                      fontWeight: 800,
                                      fontSize: '0.95rem',
                                      color: '#023047',
                                      backgroundColor: '#FFFFFF',
                                      border: '1.5px solid #99F6E4',
                                      borderRadius: '12px',
                                      height: '42px'
                                    }}
                                    value={editingTier.yearly_price ?? ''}
                                    onChange={(e) => setEditingTier({ ...editingTier, yearly_price: e.target.value === '' ? null : parseFloat(e.target.value) })}
                                  />
                                </div>
                              </div>

                              <div>
                                <label style={{ fontSize: '0.78rem', fontWeight: 700, color: '#0F766E', display: 'block', marginBottom: '5px' }}>
                                  Google Play Product ID (SKU)
                                </label>
                                <input
                                  type="text"
                                  className="admin-search-input"
                                  placeholder="e.g. presyohan_vip"
                                  style={{
                                    width: '100%',
                                    fontWeight: 700,
                                    fontSize: '0.88rem',
                                    color: '#023047',
                                    backgroundColor: '#FFFFFF',
                                    border: '1.5px solid #99F6E4',
                                    borderRadius: '12px',
                                    height: '42px',
                                    paddingLeft: '12px'
                                  }}
                                  value={editingTier.google_play_product_id ?? ''}
                                  onChange={(e) => setEditingTier({ ...editingTier, google_play_product_id: e.target.value })}
                                />
                              </div>
                            </div>

                            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: '10px', marginBottom: '12px' }}>
                              <div>
                                <label style={{ fontSize: '0.74rem', fontWeight: 700, color: '#475569', display: 'block', marginBottom: '4px' }}>
                                  Monthly Base Plan ID
                                </label>
                                <input
                                  type="text"
                                  className="admin-search-input"
                                  placeholder="vip-monthly"
                                  style={{
                                    width: '100%',
                                    fontWeight: 600,
                                    fontSize: '0.82rem',
                                    color: '#023047',
                                    backgroundColor: '#FFFFFF',
                                    border: '1px solid #CBD5E1',
                                    borderRadius: '10px',
                                    height: '38px',
                                    paddingLeft: '10px'
                                  }}
                                  value={editingTier.play_monthly_plan_id ?? ''}
                                  onChange={(e) => setEditingTier({ ...editingTier, play_monthly_plan_id: e.target.value })}
                                />
                              </div>

                              <div>
                                <label style={{ fontSize: '0.74rem', fontWeight: 700, color: '#475569', display: 'block', marginBottom: '4px' }}>
                                  Yearly Base Plan ID
                                </label>
                                <input
                                  type="text"
                                  className="admin-search-input"
                                  placeholder="vip-yearly"
                                  style={{
                                    width: '100%',
                                    fontWeight: 600,
                                    fontSize: '0.82rem',
                                    color: '#023047',
                                    backgroundColor: '#FFFFFF',
                                    border: '1px solid #CBD5E1',
                                    borderRadius: '10px',
                                    height: '38px',
                                    paddingLeft: '10px'
                                  }}
                                  value={editingTier.play_yearly_plan_id ?? ''}
                                  onChange={(e) => setEditingTier({ ...editingTier, play_yearly_plan_id: e.target.value })}
                                />
                              </div>

                              <div>
                                <label style={{ fontSize: '0.74rem', fontWeight: 700, color: '#475569', display: 'block', marginBottom: '4px' }}>
                                  Active Offer ID (Optional)
                                </label>
                                <input
                                  type="text"
                                  className="admin-search-input"
                                  placeholder="e.g. trial-7d"
                                  style={{
                                    width: '100%',
                                    fontWeight: 600,
                                    fontSize: '0.82rem',
                                    color: '#023047',
                                    backgroundColor: '#FFFFFF',
                                    border: '1px solid #CBD5E1',
                                    borderRadius: '10px',
                                    height: '38px',
                                    paddingLeft: '10px'
                                  }}
                                  value={editingTier.active_play_offer_id ?? ''}
                                  onChange={(e) => setEditingTier({ ...editingTier, active_play_offer_id: e.target.value })}
                                />
                              </div>
                            </div>

                            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '10px' }}>
                              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '7px', fontSize: '0.78rem', fontWeight: 600, color: '#334155', cursor: 'pointer' }}>
                                <input
                                  type="checkbox"
                                  checked={playMigrateExisting}
                                  onChange={(e) => setPlayMigrateExisting(e.target.checked)}
                                />
                                Migrate existing subscribers to new price
                              </label>

                              <button
                                type="button"
                                disabled={syncingPlayPrice || mutating}
                                onClick={handleSyncPriceToGooglePlay}
                                style={{
                                  padding: '9px 16px',
                                  borderRadius: '11px',
                                  border: 'none',
                                  backgroundColor: '#219EBC',
                                  color: '#FFFFFF',
                                  fontWeight: 800,
                                  fontSize: '0.82rem',
                                  cursor: syncingPlayPrice ? 'not-allowed' : 'pointer',
                                  opacity: syncingPlayPrice ? 0.7 : 1
                                }}
                              >
                                {syncingPlayPrice ? 'Syncing to Google Play...' : 'Sync Price to Google Play'}
                              </button>
                            </div>

                            <div style={{ marginTop: '8px', fontSize: '0.73rem', color: '#475569' }}>
                              Syncs both Monthly (Original Base Price above) and Yearly PHP prices to Google Play Console together.
                            </div>

                            {playSyncFeedback && (
                              <div style={{
                                marginTop: '10px',
                                padding: '9px 12px',
                                borderRadius: '10px',
                                fontSize: '0.78rem',
                                fontWeight: 700,
                                backgroundColor: playSyncFeedback.ok ? '#ECFDF5' : '#FFF5DA',
                                border: playSyncFeedback.ok ? '1px solid #6EE7B7' : '1px solid #FFB703',
                                color: playSyncFeedback.ok ? '#065F46' : '#92400E'
                              }}>
                                {playSyncFeedback.text}
                              </div>
                            )}
                          </div>
                        )}

                        {/* Sub-Card 2: Hybrid Discount & Manual Price Override */}
                        <div style={{ 
                          background: 'linear-gradient(135deg, #EFF6FF 0%, #EEF2FF 100%)', 
                          padding: '18px', 
                          borderRadius: '18px', 
                          border: '1.5px solid #BFDBFE', 
                          marginBottom: '16px' 
                        }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '14px', flexWrap: 'wrap', gap: '8px' }}>
                            <div style={{ fontSize: '0.78rem', fontWeight: 800, color: '#1E40AF', textTransform: 'uppercase', letterSpacing: '0.5px', display: 'flex', alignItems: 'center', gap: '6px' }}>
                              <span>⚡ Hybrid Discount &amp; Manual Price Override</span>
                            </div>

                            {/* Active Effective Price Live Calculation Pill */}
                            {(() => {
                              const base = editingTier.price || 0;
                              const pct = editingTier.discount_percent || 0;
                              const manual = editingTier.promo_price;
                              const autoP = pct > 0 ? base * (1 - pct / 100) : base;
                              const finalP = (manual !== null && manual !== undefined && manual !== '') ? parseFloat(manual) : autoP;
                              const isDiscounted = finalP < base;

                              return (
                                <div style={{ 
                                  fontSize: '0.78rem', 
                                  color: isDiscounted ? '#15803D' : '#1E40AF', 
                                  fontWeight: 800, 
                                  backgroundColor: isDiscounted ? '#DCFCE7' : '#FFFFFF', 
                                  border: isDiscounted ? '1.5px solid #86EFAC' : '1.5px solid #93C5FD',
                                  padding: '5px 12px', 
                                  borderRadius: '12px',
                                  display: 'flex',
                                  alignItems: 'center',
                                  gap: '8px',
                                  boxShadow: '0 2px 6px rgba(0,0,0,0.03)'
                                }}>
                                  <span>Active Paywall Price:</span>
                                  <span style={{ fontSize: '1rem', fontWeight: 900 }}>₱{finalP % 1 === 0 ? finalP : finalP.toFixed(2)}</span>
                                  {isDiscounted && (
                                    <span style={{ fontSize: '0.68rem', backgroundColor: '#22C55E', color: '#FFFFFF', padding: '2px 6px', borderRadius: '6px', fontWeight: 900 }}>
                                      SAVINGS APPLIED
                                    </span>
                                  )}
                                </div>
                              );
                            })()}
                          </div>

                          {/* Live Calculation Formula Callout Card */}
                          {(() => {
                            const base = editingTier.price || 0;
                            const pct = editingTier.discount_percent || 0;
                            const manual = editingTier.promo_price;
                            const autoP = pct > 0 ? base * (1 - pct / 100) : base;
                            const finalP = (manual !== null && manual !== undefined && manual !== '') ? parseFloat(manual) : autoP;
                            const hasManual = (manual !== null && manual !== undefined && manual !== '');

                            return (
                              <div style={{ 
                                backgroundColor: '#FFFFFF', 
                                padding: '10px 14px', 
                                borderRadius: '12px', 
                                marginBottom: '14px',
                                border: '1px solid #DBEAFE',
                                fontSize: '0.78rem',
                                color: '#1E3A8A',
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'space-between',
                                flexWrap: 'wrap',
                                gap: '8px'
                              }}>
                                <div>
                                  <span style={{ fontWeight: 800 }}>Formula Summary:</span>{' '}
                                  <span>Base ₱{base}</span>
                                  {pct > 0 && <span style={{ color: '#16A34A', fontWeight: 700 }}> - {pct}% Disc (-₱{(base * (pct / 100)).toFixed(2)})</span>}
                                  {hasManual && <span style={{ color: '#D97706', fontWeight: 800 }}> (Overridden by ₱{manual})</span>}
                                  <span> = </span>
                                  <span style={{ fontWeight: 900, color: '#15803D' }}>₱{finalP % 1 === 0 ? finalP : finalP.toFixed(2)} / {editingTier.billing_period || 'mo'}</span>
                                </div>
                                {hasManual && (
                                  <span style={{ backgroundColor: '#FEF3C7', color: '#B45309', border: '1px solid #FCD34D', padding: '2px 8px', borderRadius: '8px', fontSize: '0.7rem', fontWeight: 800 }}>
                                    ⚡ Manual Override Mode Active
                                  </span>
                                )}
                              </div>
                            );
                          })()}

                          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '16px' }}>
                            <div>
                              <label style={{ fontSize: '0.8rem', fontWeight: 700, color: '#1E3A8A', display: 'block', marginBottom: '6px' }}>
                                Discount Percentage (%)
                              </label>
                              <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
                                <input
                                  type="number"
                                  className="admin-search-input"
                                  placeholder="0"
                                  style={{ 
                                    width: '100%', 
                                    paddingRight: '36px', 
                                    fontWeight: 800, 
                                    fontSize: '1rem', 
                                    backgroundColor: '#FFFFFF', 
                                    border: '1.5px solid #93C5FD', 
                                    borderRadius: '12px', 
                                    color: '#1E3A8A',
                                    height: '44px'
                                  }}
                                  value={editingTier.discount_percent ?? ''}
                                  onChange={(e) => setEditingTier({ ...editingTier, discount_percent: parseFloat(e.target.value) || 0 })}
                                />
                                <span style={{ position: 'absolute', right: '14px', fontWeight: 900, color: '#3B82F6', fontSize: '0.9rem', pointerEvents: 'none' }}>%</span>
                              </div>
                            </div>

                            <div>
                              <label style={{ fontSize: '0.8rem', fontWeight: 700, color: '#1E3A8A', display: 'block', marginBottom: '6px' }}>
                                Manual Override Price (₱)
                              </label>
                              <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
                                <span style={{ position: 'absolute', left: '12px', fontWeight: 900, color: '#3B82F6', fontSize: '1rem', pointerEvents: 'none' }}>₱</span>
                                <input
                                  type="number"
                                  className="admin-search-input"
                                  placeholder="Optional price override..."
                                  style={{ 
                                    width: '100%', 
                                    paddingLeft: '32px', 
                                    fontWeight: 800, 
                                    fontSize: '1rem', 
                                    backgroundColor: '#FFFFFF', 
                                    border: '1.5px solid #93C5FD', 
                                    borderRadius: '12px', 
                                    color: '#1E3A8A',
                                    height: '44px'
                                  }}
                                  value={editingTier.promo_price ?? ''}
                                  onChange={(e) => setEditingTier({ ...editingTier, promo_price: e.target.value === '' ? null : parseFloat(e.target.value) })}
                                />
                              </div>
                            </div>
                          </div>
                        </div>

                        {/* Sub-Card 3: Custom Promo Badge & Custom CTA Label */}
                        <div style={{ 
                          background: 'linear-gradient(135deg, #FFF7ED 0%, #FFEDD5 100%)', 
                          padding: '18px', 
                          borderRadius: '18px', 
                          border: '1.5px solid #FFEDD5' 
                        }}>
                          {/* Custom Promo Badge Text */}
                          <div style={{ marginBottom: '18px' }}>
                            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '6px' }}>
                              <label style={{ fontSize: '0.8rem', fontWeight: 800, color: '#C2410C' }}>
                                Custom Promo Badge Text
                              </label>

                              {/* LIVE BADGE PREVIEW CHIP */}
                              <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                                <span style={{ fontSize: '0.7rem', color: '#9A3412', fontWeight: 700 }}>Badge Preview:</span>
                                <span style={{ 
                                  padding: '3px 9px', 
                                  backgroundColor: isVipTierId(editingTier.tier_id) ? '#E0F2FE' : '#FFF3E0',
                                  color: isVipTierId(editingTier.tier_id) ? '#0891B2' : '#FB8500',
                                  border: isVipTierId(editingTier.tier_id) ? '1px solid #0891B2' : '1px solid #FB8500',
                                  borderRadius: '8px',
                                  fontSize: '0.72rem',
                                  fontWeight: 900
                                }}>
                                  {editingTier.promo_badge || 'NONE'}
                                </span>
                              </div>
                            </div>

                            <input
                              type="text"
                              className="admin-search-input"
                              placeholder="e.g. '50% OFF', 'SAVE 50%', or '7 DAYS TRIAL'"
                              style={{ 
                                width: '100%', 
                                fontWeight: 800, 
                                fontSize: '0.95rem', 
                                color: '#EA580C', 
                                backgroundColor: '#FFFFFF', 
                                border: '1.5px solid #FDBA74', 
                                borderRadius: '12px',
                                height: '42px',
                                paddingLeft: '14px'
                              }}
                              value={editingTier.promo_badge ?? ''}
                              onChange={(e) => setEditingTier({ ...editingTier, promo_badge: e.target.value })}
                            />

                            <div style={{ display: 'flex', gap: '6px', marginTop: '8px', flexWrap: 'wrap', alignItems: 'center' }}>
                              <span style={{ fontSize: '0.72rem', color: '#9A3412', fontWeight: 700 }}>Quick tags:</span>
                              {['50% OFF', 'SAVE 50%', '7 DAYS TRIAL', 'BEST VALUE', 'HOLIDAY PROMO'].map((tag) => {
                                const isActive = editingTier.promo_badge === tag;
                                return (
                                  <button
                                    key={tag}
                                    type="button"
                                    onClick={() => setEditingTier({ ...editingTier, promo_badge: tag })}
                                    style={{ 
                                      background: isActive ? '#EA580C' : '#FFFFFF', 
                                      border: '1.5px solid #FDBA74', 
                                      borderRadius: '10px', 
                                      fontSize: '0.72rem', 
                                      padding: '4px 10px', 
                                      color: isActive ? '#FFFFFF' : '#EA580C', 
                                      cursor: 'pointer', 
                                      fontWeight: 800,
                                      transition: 'all 0.15s ease',
                                      boxShadow: isActive ? '0 2px 8px rgba(234, 88, 12, 0.25)' : 'none'
                                    }}
                                  >
                                    {isActive ? '✓ ' : '+ '}{tag}
                                  </button>
                                );
                              })}
                            </div>
                          </div>

                          {/* Custom CTA Button Label Override */}
                          <div>
                            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '8px', flexWrap: 'wrap', gap: '6px' }}>
                              <label style={{ fontSize: '0.8rem', fontWeight: 800, color: '#C2410C', display: 'flex', alignItems: 'center', gap: '6px' }}>
                                <span>👉 Custom CTA Button Label Override</span>
                                <span style={{ backgroundColor: '#EA580C', color: '#FFFFFF', fontSize: '0.62rem', padding: '1px 5px', borderRadius: '5px', fontWeight: 900 }}>[NEW]</span>
                              </label>
                            </div>

                            {/* 3D LIVE MOBILE CTA BUTTON PREVIEW CARD */}
                            {(() => {
                              const baseP = editingTier.price || 0;
                              const discP = editingTier.discount_percent || 0;
                              const manualP = editingTier.promo_price;
                              const autoP = discP > 0 ? baseP * (1 - discP / 100) : baseP;
                              const finalP = (manualP !== null && manualP !== undefined && manualP !== '') ? parseFloat(manualP) : autoP;
                              const formattedPrice = finalP % 1 === 0 ? `₱${finalP}` : `₱${finalP.toFixed(2)}`;
                              const isPro = editingTier.tier_id === 'pro';
                              const isVip = isVipTierId(editingTier.tier_id);
                              const defaultCtaText = isVip
                                ? `UPGRADE TO ${(editingTier.name || 'VIP').toUpperCase()} (${formattedPrice}/MO)`
                                : isPro
                                ? `UPGRADE TO PRO (${formattedPrice}/MO)`
                                : 'CURRENT ACTIVE PLAN';
                              const activeCtaText = editingTier.cta_button_text?.trim() ? editingTier.cta_button_text : defaultCtaText;

                              return (
                                <div style={{ 
                                  backgroundColor: '#FFFFFF', 
                                  padding: '12px 16px', 
                                  borderRadius: '14px', 
                                  marginBottom: '12px',
                                  border: '1px solid #FDBA74',
                                  boxShadow: '0 4px 12px rgba(251, 133, 0, 0.08)'
                                }}>
                                  <div style={{ fontSize: '0.7rem', color: '#9A3412', fontWeight: 800, textTransform: 'uppercase', letterSpacing: '0.5px', marginBottom: '6px' }}>
                                    📱 Live 3D Mobile Button Component Preview:
                                  </div>
                                  <div style={{
                                    width: '100%',
                                    padding: '11px 16px',
                                    backgroundColor: isVip ? '#219EBC' : isPro ? '#FB8500' : 'transparent',
                                    color: isVip || isPro ? '#FFFFFF' : '#FB8500',
                                    border: isVip || isPro ? 'none' : '1.5px solid #FB8500',
                                    borderRadius: '12px',
                                    fontWeight: 900,
                                    fontSize: '0.88rem',
                                    textAlign: 'center',
                                    boxShadow: isVip ? '0 6px 16px rgba(33, 158, 188, 0.3)' : isPro ? '0 6px 16px rgba(251, 133, 0, 0.3)' : 'none',
                                    letterSpacing: '0.2px',
                                    transition: 'all 0.2s ease'
                                  }}>
                                    {activeCtaText}
                                  </div>
                                </div>
                              );
                            })()}

                            <input
                              type="text"
                              className="admin-search-input"
                              placeholder="e.g. 'Proceed 7 days Trial', 'CLAIM PRO DEAL', or 'GET STARTED'"
                              style={{ 
                                width: '100%', 
                                fontWeight: 800, 
                                fontSize: '0.95rem', 
                                color: '#0F172A', 
                                backgroundColor: '#FFFFFF', 
                                border: '1.5px solid #FDBA74', 
                                borderRadius: '12px',
                                padding: '12px 14px'
                              }}
                              value={editingTier.cta_button_text ?? ''}
                              onChange={(e) => setEditingTier({ ...editingTier, cta_button_text: e.target.value })}
                            />

                            <div style={{ display: 'flex', gap: '6px', marginTop: '10px', flexWrap: 'wrap', alignItems: 'center' }}>
                              <span style={{ fontSize: '0.72rem', color: '#9A3412', fontWeight: 700 }}>CTA presets:</span>
                              {['Proceed 7 days Trial', 'UPGRADE TO PRO', 'CLAIM VIP DEAL', 'GET STARTED FREE'].map((cta) => {
                                const isActive = editingTier.cta_button_text === cta;
                                return (
                                  <button
                                    key={cta}
                                    type="button"
                                    onClick={() => setEditingTier({ ...editingTier, cta_button_text: cta })}
                                    style={{ 
                                      background: isActive ? '#EA580C' : '#FFFFFF', 
                                      border: '1.5px solid #FDBA74', 
                                      borderRadius: '10px', 
                                      fontSize: '0.72rem', 
                                      padding: '4px 10px', 
                                      color: isActive ? '#FFFFFF' : '#C2410C', 
                                      cursor: 'pointer', 
                                      fontWeight: 800,
                                      transition: 'all 0.15s ease',
                                      boxShadow: isActive ? '0 2px 8px rgba(234, 88, 12, 0.25)' : 'none'
                                    }}
                                  >
                                    {isActive ? '✓ ' : '+ '}{cta}
                                  </button>
                                );
                              })}
                              {editingTier.cta_button_text && (
                                <button
                                  type="button"
                                  onClick={() => setEditingTier({ ...editingTier, cta_button_text: '' })}
                                  style={{ background: '#FEF2F2', border: '1.5px solid #FCA5A5', borderRadius: '10px', fontSize: '0.72rem', padding: '4px 10px', color: '#DC2626', cursor: 'pointer', fontWeight: 800 }}
                                >
                                  Reset CTA to Default
                                </button>
                              )}
                            </div>
                          </div>
                        </div>

                        {/* Sub-Card 4: Scheduled Promo Timeframe (Start & Expiration) */}
                        <div style={{ 
                          background: 'linear-gradient(135deg, #F0FDF4 0%, #DCFCE7 100%)', 
                          padding: '18px', 
                          borderRadius: '18px', 
                          border: '1.5px solid #86EFAC',
                          marginTop: '18px'
                        }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '12px', flexWrap: 'wrap', gap: '8px' }}>
                            <div style={{ fontSize: '0.78rem', fontWeight: 800, color: '#166534', textTransform: 'uppercase', letterSpacing: '0.5px' }}>
                              Scheduled Promo Timeframe (Start &amp; Expiration)
                            </div>

                            {/* Live Schedule Status Pill */}
                            {(() => {
                              const status = getPromoScheduleStatus(editingTier);
                              return (
                                <span style={{ 
                                  fontSize: '0.75rem', 
                                  fontWeight: 800, 
                                  color: status.color, 
                                  backgroundColor: status.bg, 
                                  border: `1px solid ${status.color}`, 
                                  padding: '4px 10px', 
                                  borderRadius: '12px' 
                                }}>
                                  {status.label}
                                </span>
                              );
                            })()}
                          </div>

                          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '16px', marginBottom: '14px' }}>
                            <div>
                              <label style={{ fontSize: '0.8rem', fontWeight: 700, color: '#14532D', display: 'block', marginBottom: '6px' }}>
                                Promo Start Date &amp; Time (Optional)
                              </label>
                              <input
                                type="datetime-local"
                                className="admin-search-input"
                                style={{ 
                                  width: '100%', 
                                  fontWeight: 700, 
                                  fontSize: '0.9rem', 
                                  color: '#14532D', 
                                  backgroundColor: '#FFFFFF', 
                                  border: '1.5px solid #86EFAC', 
                                  borderRadius: '12px',
                                  height: '42px',
                                  padding: '8px 12px'
                                }}
                                value={toDatetimeLocal(editingTier.promo_start_at)}
                                onChange={(e) => setEditingTier({ ...editingTier, promo_start_at: e.target.value ? new Date(e.target.value).toISOString() : null })}
                              />
                            </div>

                            <div>
                              <label style={{ fontSize: '0.8rem', fontWeight: 700, color: '#14532D', display: 'block', marginBottom: '6px' }}>
                                Promo End Date &amp; Time (Optional Expiration)
                              </label>
                              <input
                                type="datetime-local"
                                className="admin-search-input"
                                style={{ 
                                  width: '100%', 
                                  fontWeight: 700, 
                                  fontSize: '0.9rem', 
                                  color: '#14532D', 
                                  backgroundColor: '#FFFFFF', 
                                  border: '1.5px solid #86EFAC', 
                                  borderRadius: '12px',
                                  height: '42px',
                                  padding: '8px 12px'
                                }}
                                value={toDatetimeLocal(editingTier.promo_end_at)}
                                onChange={(e) => setEditingTier({ ...editingTier, promo_end_at: e.target.value ? new Date(e.target.value).toISOString() : null })}
                              />
                            </div>
                          </div>

                          {/* Quick Schedule Presets */}
                          <div style={{ display: 'flex', gap: '8px', flexWrap: 'wrap', alignItems: 'center' }}>
                            <span style={{ fontSize: '0.72rem', color: '#166534', fontWeight: 700 }}>Quick Schedule Presets:</span>
                            <button
                              type="button"
                              onClick={setSchedule7Days}
                              style={{ padding: '6px 12px', borderRadius: '10px', backgroundColor: '#FFFFFF', border: '1.5px solid #86EFAC', color: '#15803D', fontWeight: 800, fontSize: '0.75rem', cursor: 'pointer' }}
                            >
                              +7 Days
                            </button>
                            <button
                              type="button"
                              onClick={setSchedule30Days}
                              style={{ padding: '6px 12px', borderRadius: '10px', backgroundColor: '#FFFFFF', border: '1.5px solid #86EFAC', color: '#15803D', fontWeight: 800, fontSize: '0.75rem', cursor: 'pointer' }}
                            >
                              +30 Days
                            </button>
                            <button
                              type="button"
                              onClick={setScheduleEndOfMonth}
                              style={{ padding: '6px 12px', borderRadius: '10px', backgroundColor: '#FFFFFF', border: '1.5px solid #86EFAC', color: '#15803D', fontWeight: 800, fontSize: '0.75rem', cursor: 'pointer' }}
                            >
                              End of Current Month
                            </button>
                            <button
                              type="button"
                              onClick={clearPromoSchedule}
                              style={{ padding: '6px 12px', borderRadius: '10px', backgroundColor: '#FEF2F2', border: '1.5px solid #FCA5A5', color: '#DC2626', fontWeight: 800, fontSize: '0.75rem', cursor: 'pointer' }}
                            >
                              Clear Schedule / Permanent
                            </button>
                          </div>

                          {/* Custom Expiry Notice Label Override (Pure Standing Text) */}
                          <div style={{ marginTop: '16px', paddingTop: '14px', borderTop: '1px solid #BBF7D0' }}>
                            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '6px', flexWrap: 'wrap', gap: '6px' }}>
                              <label style={{ fontSize: '0.8rem', fontWeight: 800, color: '#166534' }}>
                                Custom Expiration Notice Label Override
                              </label>

                              {getPromoExpirationNotice(editingTier) && (
                                <div style={{ fontSize: '0.72rem', color: '#15803D', fontWeight: 800 }}>
                                  Active Display: <span style={{ color: '#6B7280', fontWeight: 800 }}>"{getPromoExpirationNotice(editingTier)}"</span>
                                </div>
                              )}
                            </div>

                            <input
                              type="text"
                              className="admin-search-input"
                              placeholder="e.g. 'Special offer valid until Nov 30, 2026' or 'Offer ends soon'"
                              style={{ 
                                width: '100%', 
                                fontWeight: 800, 
                                fontSize: '0.95rem', 
                                color: '#14532D', 
                                backgroundColor: '#FFFFFF', 
                                border: '1.5px solid #86EFAC', 
                                borderRadius: '12px',
                                height: '42px',
                                paddingLeft: '14px'
                              }}
                              value={editingTier.promo_expiry_label ?? ''}
                              onChange={(e) => setEditingTier({ ...editingTier, promo_expiry_label: e.target.value })}
                            />

                            {/* Expiry Label Presets */}
                            <div style={{ display: 'flex', gap: '6px', marginTop: '8px', flexWrap: 'wrap', alignItems: 'center' }}>
                              <span style={{ fontSize: '0.72rem', color: '#166534', fontWeight: 700 }}>Quick Presets:</span>
                              {(() => {
                                const autoDateLabel = editingTier.promo_end_at 
                                  ? `Special offer valid until ${new Date(editingTier.promo_end_at).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' })}`
                                  : 'Special offer valid until Dec 31, 2026';
                                
                                const presets = [
                                  autoDateLabel,
                                  'Limited Time Offer',
                                  'Valid Until Supplies Last',
                                  'Ends End of Month'
                                ];

                                return presets.map((label) => {
                                  const isActive = editingTier.promo_expiry_label === label;
                                  return (
                                    <button
                                      key={label}
                                      type="button"
                                      onClick={() => setEditingTier({ ...editingTier, promo_expiry_label: label })}
                                      style={{ 
                                        background: isActive ? '#15803D' : '#FFFFFF', 
                                        border: '1.5px solid #86EFAC', 
                                        borderRadius: '10px', 
                                        fontSize: '0.72rem', 
                                        padding: '4px 10px', 
                                        color: isActive ? '#FFFFFF' : '#15803D', 
                                        cursor: 'pointer', 
                                        fontWeight: 800,
                                        transition: 'all 0.15s ease',
                                        boxShadow: isActive ? '0 2px 8px rgba(21, 128, 61, 0.25)' : 'none'
                                      }}
                                    >
                                      {isActive ? '✓ ' : '+ '}{label}
                                    </button>
                                  );
                                });
                              })()}

                              {editingTier.promo_expiry_label && (
                                <button
                                  type="button"
                                  onClick={() => setEditingTier({ ...editingTier, promo_expiry_label: '' })}
                                  style={{ background: '#FEF2F2', border: '1.5px solid #FCA5A5', borderRadius: '10px', fontSize: '0.72rem', padding: '4px 10px', color: '#DC2626', cursor: 'pointer', fontWeight: 800 }}
                                >
                                  Reset Expiry Text
                                </button>
                              )}
                            </div>
                          </div>
                        </div>
                      </div>

                      {/* Section 2: 🏢 CAPACITY CAPS & QUOTAS */}
                      <div 
                        id="modal-sec-quotas"
                        style={{ 
                          backgroundColor: '#FFFFFF', 
                          padding: '22px', 
                          borderRadius: '24px', 
                          marginBottom: '24px', 
                          border: '1.5px solid #E2E8F0',
                          boxShadow: '0 8px 24px rgba(0,0,0,0.04)'
                        }}
                      >
                        <div style={{ fontSize: '0.95rem', fontWeight: 900, color: '#0F172A', marginBottom: '16px', textTransform: 'uppercase', letterSpacing: '0.5px', display: 'flex', alignItems: 'center', gap: '8px' }}>
                          <span>🏢 Merchant Capacity Caps &amp; AI Quotas</span>
                        </div>

                        {/* Sub-Grid 0: Dynamic Upgraded POS Store Slots (Admin-Configurable!) */}
                        <div style={{
                          background: 'linear-gradient(135deg, #F0FDFA 0%, #E0F2FE 100%)',
                          padding: '16px',
                          borderRadius: '16px',
                          marginBottom: '14px',
                          border: '1.5px solid #5EEAD4'
                        }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '10px', flexWrap: 'wrap', gap: '8px' }}>
                            <div style={{ fontSize: '0.78rem', fontWeight: 900, color: '#0F766E', textTransform: 'uppercase', letterSpacing: '0.5px' }}>
                              🏪 Upgraded POS Store Slots (Dynamic)
                            </div>
                            <span style={{
                              fontSize: '0.74rem',
                              fontWeight: 800,
                              padding: '3px 10px',
                              borderRadius: '10px',
                              backgroundColor: '#FFFFFF',
                              color: '#0F766E',
                              border: '1px solid #99F6E4'
                            }}>
                              Live: {formatPosSlots(editingTier.max_pos_stores)}
                            </span>
                          </div>

                          <div style={{ display: 'grid', gridTemplateColumns: '180px 1fr', gap: '14px', alignItems: 'center' }}>
                            <div>
                              <label style={{ fontSize: '0.76rem', fontWeight: 700, color: '#115E59', display: 'block', marginBottom: '4px' }}>
                                Max POS Stores (max_pos_stores)
                              </label>
                              <input
                                type="number"
                                min="0"
                                className="admin-search-input"
                                style={{
                                  width: '100%',
                                  fontWeight: 900,
                                  fontSize: '1.05rem',
                                  borderRadius: '10px',
                                  backgroundColor: '#FFFFFF',
                                  border: '1.5px solid #2DD4BF',
                                  color: '#0F172A'
                                }}
                                value={editingTier.max_pos_stores ?? 0}
                                onChange={(e) => {
                                  const parsed = parseInt(e.target.value, 10);
                                  setEditingTier({ ...editingTier, max_pos_stores: isNaN(parsed) ? 0 : Math.max(0, parsed) });
                                }}
                              />
                            </div>
                            <div style={{ fontSize: '0.78rem', color: '#115E59', lineHeight: 1.45 }}>
                              Set <strong>0</strong> for Standard Stores only (no POS), any number (e.g. <strong>1, 3, 5, 10</strong>) so owners pick which stores to upgrade, or <strong>999999</strong> for Unlimited POS (every store auto-unlocks).
                            </div>
                          </div>

                          <div style={{ display: 'flex', gap: '6px', marginTop: '10px', flexWrap: 'wrap', alignItems: 'center' }}>
                            <span style={{ fontSize: '0.72rem', fontWeight: 700, color: '#0F766E' }}>Quick Slots:</span>
                            {[
                              { val: 0, label: '0 (No POS)' },
                              { val: 1, label: '1 Store' },
                              { val: 3, label: '3 Stores' },
                              { val: 5, label: '5 Stores' },
                              { val: 10, label: '10 Stores' },
                              { val: 999999, label: 'Unlimited ∞' }
                            ].map((preset) => {
                              const isSelected = Number(editingTier.max_pos_stores ?? 0) === preset.val;
                              return (
                                <button
                                  key={preset.val}
                                  type="button"
                                  onClick={() => setEditingTier({ ...editingTier, max_pos_stores: preset.val })}
                                  style={{
                                    padding: '4px 10px',
                                    borderRadius: '8px',
                                    border: '1.5px solid #2DD4BF',
                                    backgroundColor: isSelected ? '#0F766E' : '#FFFFFF',
                                    color: isSelected ? '#FFFFFF' : '#0F766E',
                                    fontWeight: 800,
                                    fontSize: '0.72rem',
                                    cursor: 'pointer'
                                  }}
                                >
                                  {preset.label}
                                </button>
                              );
                            })}
                          </div>
                        </div>

                        {/* Sub-Grid 1: Store & Staff Limits */}
                        <div style={{ backgroundColor: '#F8FAFC', padding: '16px', borderRadius: '16px', marginBottom: '14px', border: '1px solid #E2E8F0' }}>
                          <div style={{ fontSize: '0.75rem', fontWeight: 800, color: '#475569', marginBottom: '10px', textTransform: 'uppercase' }}>
                            🏬 Store &amp; Staff Capacities
                          </div>
                          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '14px', marginBottom: '12px' }}>
                            <div>
                              <label style={{ fontSize: '0.78rem', fontWeight: 700, color: '#475569' }}>Owned Store Limit</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_stores}
                                onChange={(e) => setEditingTier({ ...editingTier, max_stores: parseInt(e.target.value, 10) || 1 })}
                              />
                            </div>
                            <div>
                              <label style={{ fontSize: '0.78rem', fontWeight: 700, color: '#475569' }}>Staff Limit / Store</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_staff_per_store}
                                onChange={(e) => setEditingTier({ ...editingTier, max_staff_per_store: parseInt(e.target.value, 10) || 1 })}
                              />
                            </div>
                          </div>

                          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '14px' }}>
                            <div>
                              <label style={{ fontSize: '0.78rem', fontWeight: 700, color: '#475569' }}>Category Limit / Store</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_categories_per_store ?? 10}
                                onChange={(e) => setEditingTier({ ...editingTier, max_categories_per_store: parseInt(e.target.value, 10) || 10 })}
                              />
                            </div>
                            <div>
                              <label style={{ fontSize: '0.78rem', fontWeight: 700, color: '#475569' }}>Items Limit / Store</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_items_per_store}
                                onChange={(e) => setEditingTier({ ...editingTier, max_items_per_store: parseInt(e.target.value, 10) || 100 })}
                              />
                            </div>
                          </div>
                        </div>

                        {/* Sub-Grid 2: AI & Image Parser Quotas */}
                        <div style={{ backgroundColor: '#F8FAFC', padding: '16px', borderRadius: '16px', marginBottom: '14px', border: '1px solid #E2E8F0' }}>
                          <div style={{ fontSize: '0.75rem', fontWeight: 800, color: '#475569', marginBottom: '10px', textTransform: 'uppercase' }}>
                            🤖 AI &amp; Photo Parser Daily Quotas
                          </div>
                          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '14px' }}>
                            <div>
                              <label style={{ fontSize: '0.78rem', fontWeight: 700, color: '#475569' }}>Daily AI Parser Quota (/day)</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_ai_parses_per_day}
                                onChange={(e) => setEditingTier({ ...editingTier, max_ai_parses_per_day: parseInt(e.target.value, 10) || 3 })}
                              />
                            </div>
                            <div>
                              <label style={{ fontSize: '0.78rem', fontWeight: 700, color: '#475569' }}>Photo Scans Quota (/day)</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_photo_scans_per_day ?? 3}
                                onChange={(e) => setEditingTier({ ...editingTier, max_photo_scans_per_day: parseInt(e.target.value, 10) || 3 })}
                              />
                            </div>
                          </div>
                        </div>

                        {/* Sub-Grid 3: Customer & Suki Quotas */}
                        <div style={{ backgroundColor: '#F8FAFC', padding: '16px', borderRadius: '16px', border: '1px solid #E2E8F0' }}>
                          <div style={{ fontSize: '0.75rem', fontWeight: 800, color: '#2563EB', marginBottom: '10px', textTransform: 'uppercase' }}>
                            👥 Customer &amp; Suki Account Quotas
                          </div>
                          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: '12px' }}>
                            <div>
                              <label style={{ fontSize: '0.75rem', fontWeight: 700, color: '#475569' }}>Suking Tindahan</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_suki_partners ?? 5}
                                onChange={(e) => setEditingTier({ ...editingTier, max_suki_partners: parseInt(e.target.value, 10) || 5 })}
                              />
                            </div>
                            <div>
                              <label style={{ fontSize: '0.75rem', fontWeight: 700, color: '#475569' }}>Presyohan Store</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_presyohan_stores ?? 5}
                                onChange={(e) => setEditingTier({ ...editingTier, max_presyohan_stores: parseInt(e.target.value, 10) || 5 })}
                              />
                            </div>
                            <div>
                              <label style={{ fontSize: '0.75rem', fontWeight: 700, color: '#475569' }}>Internet Search (/day)</label>
                              <input
                                type="number"
                                className="admin-search-input"
                                style={{ width: '100%', marginTop: '4px', fontWeight: 800, borderRadius: '10px' }}
                                value={editingTier.max_internet_searches_per_day ?? 3}
                                onChange={(e) => setEditingTier({ ...editingTier, max_internet_searches_per_day: parseInt(e.target.value, 10) || 3 })}
                              />
                            </div>
                          </div>
                        </div>
                      </div>

                      {/* Section 3: ⚡ FEATURE FLAGS & CAPABILITIES */}
                      <div 
                        id="modal-sec-features"
                        style={{ 
                          backgroundColor: '#FFFFFF', 
                          padding: '22px', 
                          borderRadius: '24px', 
                          marginBottom: '24px', 
                          border: '1.5px solid #E2E8F0',
                          boxShadow: '0 8px 24px rgba(0,0,0,0.04)'
                        }}
                      >
                        <div style={{ fontSize: '0.95rem', fontWeight: 900, color: '#0F172A', marginBottom: '16px', textTransform: 'uppercase', letterSpacing: '0.5px', display: 'flex', alignItems: 'center', gap: '8px' }}>
                          <span>⚡ Feature Flags &amp; Capabilities</span>
                        </div>
                        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '12px' }}>
                          {[
                            { key: 'has_price_cloning', label: '📋 Store Items Cloning' },
                            { key: 'has_customer_pairing', label: '🤝 Customer Pairing' },
                            { key: 'has_excel_export', label: '📊 Convert to Excel' },
                            { key: 'has_pdf_export', label: '📄 Convert to PDF' },
                            { key: 'has_notes_export', label: '📝 Convert as Notes' },
                            { key: 'has_priority_support', label: '👑 24/7 VIP Support' }
                          ].map(item => {
                            const isChecked = !!editingTier[item.key];
                            return (
                              <label 
                                key={item.key}
                                style={{ 
                                  display: 'flex', 
                                  alignItems: 'center', 
                                  justify: 'space-between', 
                                  backgroundColor: isChecked ? '#ECFDF5' : '#F8FAFC', 
                                  border: isChecked ? '1.5px solid #10B981' : '1px solid #E2E8F0',
                                  padding: '12px 16px', 
                                  borderRadius: '14px', 
                                  cursor: 'pointer',
                                  fontWeight: 800,
                                  fontSize: '0.85rem',
                                  color: isChecked ? '#047857' : '#475569',
                                  transition: 'all 0.2s ease',
                                  boxShadow: isChecked ? '0 4px 12px rgba(16, 185, 129, 0.08)' : 'none'
                                }}
                              >
                                <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                                  <span>{item.label}</span>
                                </div>
                                <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                                  <span style={{ 
                                    fontSize: '0.65rem', 
                                    padding: '2px 6px', 
                                    borderRadius: '6px', 
                                    backgroundColor: isChecked ? '#10B981' : '#CBD5E1', 
                                    color: '#FFFFFF',
                                    fontWeight: 900
                                  }}>
                                    {isChecked ? 'ENABLED' : 'OFF'}
                                  </span>
                                  <input
                                    type="checkbox"
                                    checked={isChecked}
                                    onChange={(e) => setEditingTier({ ...editingTier, [item.key]: e.target.checked })}
                                    style={{ width: '18px', height: '18px', accentColor: '#10B981', cursor: 'pointer' }}
                                  />
                                </div>
                              </label>
                            );
                          })}
                        </div>
                      </div>

                      {/* Section 4: 📋 CATEGORIZED BENEFIT BULLET POINTS (MERCHANT VS CUSTOMER/SUKI) */}
                      <div 
                        id="modal-sec-benefits"
                        style={{ 
                          backgroundColor: '#FFF7ED', 
                          padding: '22px', 
                          borderRadius: '24px', 
                          marginBottom: '24px', 
                          border: '1.5px solid #FFEDD5',
                          boxShadow: '0 8px 24px rgba(251, 133, 0, 0.05)'
                        }}
                      >
                        <div style={{ fontSize: '0.95rem', fontWeight: 900, color: '#C2410C', marginBottom: '6px', textTransform: 'uppercase', letterSpacing: '0.5px', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                          <span>📋 Categorized Plan Feature Bullets</span>
                          <span style={{ fontSize: '0.75rem', color: '#EA580C', fontWeight: 800 }}>
                            🖐️ Drag &amp; Drop or ⬆️⬇️ to Re-order
                          </span>
                        </div>
                        <div style={{ fontSize: '0.8rem', color: '#7C2D12', marginBottom: '16px', fontWeight: 600 }}>
                          Features are grouped into <strong>Store &amp; Merchant</strong> and <strong>Customer &amp; Suki Partner</strong> sections on mobile tier cards and paywall.
                        </div>

                        {/* Unified Add Feature Input with Category Selector */}
                        <div style={{ backgroundColor: '#FFFFFF', padding: '16px', borderRadius: '18px', marginBottom: '18px', border: '1.5px solid #FED7AA', boxShadow: '0 4px 12px rgba(251, 133, 0, 0.06)' }}>
                          <div style={{ fontSize: '0.75rem', fontWeight: 800, color: '#9A3412', textTransform: 'uppercase', marginBottom: '10px' }}>
                            ➕ Add New Feature Bullet:
                          </div>

                          {/* Category Choice Pills */}
                          <div style={{ display: 'flex', gap: '10px', marginBottom: '12px' }}>
                            <label style={{
                              display: 'flex',
                              alignItems: 'center',
                              gap: '6px',
                              padding: '6px 14px',
                              borderRadius: '10px',
                              backgroundColor: newBenefitCategory === 'merchant' ? '#FFF7ED' : '#F8FAFC',
                              border: newBenefitCategory === 'merchant' ? '2px solid #FB8500' : '1px solid #CBD5E1',
                              color: newBenefitCategory === 'merchant' ? '#C2410C' : '#64748B',
                              fontWeight: 800,
                              fontSize: '0.82rem',
                              cursor: 'pointer',
                              transition: 'all 0.15s ease'
                            }}>
                              <input 
                                type="radio" 
                                name="benefitCategoryRadio" 
                                checked={newBenefitCategory === 'merchant'} 
                                onChange={() => setNewBenefitCategory('merchant')}
                                style={{ accentColor: '#FB8500' }}
                              />
                              <span>🏬 Store &amp; Merchant Feature</span>
                            </label>

                            <label style={{
                              display: 'flex',
                              alignItems: 'center',
                              gap: '6px',
                              padding: '6px 14px',
                              borderRadius: '10px',
                              backgroundColor: newBenefitCategory === 'customer' ? '#F0FDFA' : '#F8FAFC',
                              border: newBenefitCategory === 'customer' ? '2px solid #00897B' : '1px solid #CBD5E1',
                              color: newBenefitCategory === 'customer' ? '#0F766E' : '#64748B',
                              fontWeight: 800,
                              fontSize: '0.82rem',
                              cursor: 'pointer',
                              transition: 'all 0.15s ease'
                            }}>
                              <input 
                                type="radio" 
                                name="benefitCategoryRadio" 
                                checked={newBenefitCategory === 'customer'} 
                                onChange={() => setNewBenefitCategory('customer')}
                                style={{ accentColor: '#00897B' }}
                              />
                              <span>🤝 Customer &amp; Suki Feature</span>
                            </label>
                          </div>

                          <div style={{ display: 'flex', gap: '10px' }}>
                            <input
                              type="text"
                              className="admin-search-input"
                              placeholder={newBenefitCategory === 'merchant' ? "Type merchant feature (e.g. 'Unlocked Customer Pairing (suki)', 'Convert to PDF')..." : "Type suki feature (e.g. 'Suking Tindahan Partners: 15 Partners', 'Presyohan Store Limit: 15 Stores')..."}
                              value={newBenefitText}
                              onChange={(e) => setNewBenefitText(e.target.value)}
                              onKeyDown={(e) => {
                                if (e.key === 'Enter') {
                                  e.preventDefault();
                                  handleAddBenefit(newBenefitCategory);
                                }
                              }}
                              style={{ flex: 1, fontWeight: 700, borderRadius: '12px', padding: '10px 14px', border: '1.5px solid #FED7AA', fontSize: '0.88rem' }}
                            />
                            <button
                              type="button"
                              onClick={() => handleAddBenefit(newBenefitCategory)}
                              style={{ 
                                backgroundColor: newBenefitCategory === 'customer' ? '#00897B' : '#FB8500', 
                                color: '#FFFFFF', 
                                border: 'none', 
                                padding: '10px 22px', 
                                borderRadius: '12px', 
                                fontWeight: 900, 
                                cursor: 'pointer', 
                                boxShadow: '0 4px 12px rgba(0,0,0,0.15)', 
                                fontSize: '0.88rem',
                                transition: 'all 0.15s ease'
                              }}
                            >
                              + Add to {newBenefitCategory === 'customer' ? 'Customer' : 'Merchant'}
                            </button>
                          </div>
                        </div>

                        {/* SUB-SECTION 1: 🏬 STORE & MERCHANT FEATURES */}
                        <div style={{ backgroundColor: '#FFFFFF', padding: '16px', borderRadius: '18px', marginBottom: '18px', border: '1.5px solid #FED7AA' }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '12px' }}>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                              <span style={{ fontSize: '1rem', fontWeight: 900, color: '#C2410C', textTransform: 'uppercase' }}>
                                🏬 Store &amp; Merchant Features
                              </span>
                              <span style={{ fontSize: '0.72rem', fontWeight: 900, backgroundColor: '#FFF7ED', color: '#EA580C', padding: '2px 8px', borderRadius: '8px', border: '1px solid #FED7AA' }}>
                                {(editingTier.merchant_benefits || []).length} items
                              </span>
                            </div>
                          </div>

                          {/* Quick Presets for Merchant */}
                          <div style={{ marginBottom: '12px' }}>
                            <div style={{ fontSize: '0.68rem', color: '#9A3412', fontWeight: 800, textTransform: 'uppercase', marginBottom: '6px' }}>
                              ⚡ Quick Add Merchant Presets:
                            </div>
                            <div style={{ display: 'flex', gap: '6px', flexWrap: 'wrap' }}>
                              {[
                                'Full POS Counter Checkout & E-Receipts',
                                'Live Inventory & Stock Auto-Deduct',
                                'Lista Utang Ledger & Store Expenses',
                                'Unlocked Customer Pairing (suki)',
                                'Convert to PDF',
                                'Convert to Excel',
                                'Price Cloning & Export',
                                'Multi-Branch Inventory Sync',
                                'AI Daily Price Scanner',
                                '24/7 VIP Priority Support'
                              ].map(preset => (
                                <button
                                  key={preset}
                                  type="button"
                                  onClick={() => handleAddBenefit('merchant', preset)}
                                  style={{
                                    padding: '4px 10px',
                                    borderRadius: '8px',
                                    backgroundColor: '#FFF7ED',
                                    border: '1px solid #FDBA74',
                                    color: '#EA580C',
                                    fontWeight: 800,
                                    fontSize: '0.72rem',
                                    cursor: 'pointer'
                                  }}
                                >
                                  + {preset}
                                </button>
                              ))}
                            </div>
                          </div>

                          {/* Draggable Merchant Benefits List */}
                          <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                            {(editingTier.merchant_benefits || []).length === 0 ? (
                              <div style={{ padding: '12px', textAlign: 'center', color: '#94A3B8', fontSize: '0.8rem', fontStyle: 'italic' }}>
                                No custom merchant features yet. Uses default limits on mobile.
                              </div>
                            ) : (
                              (editingTier.merchant_benefits || []).map((b, idx, arr) => (
                                <div 
                                  key={idx}
                                  draggable
                                  onDragStart={(e) => {
                                    e.dataTransfer.setData('text/plain', idx);
                                    e.currentTarget.style.opacity = '0.5';
                                  }}
                                  onDragEnd={(e) => {
                                    e.currentTarget.style.opacity = '1';
                                  }}
                                  onDragOver={(e) => e.preventDefault()}
                                  onDrop={(e) => {
                                    e.preventDefault();
                                    const fromIdx = parseInt(e.dataTransfer.getData('text/plain'), 10);
                                    if (!isNaN(fromIdx) && fromIdx !== idx) {
                                      handleReorderBenefit('merchant', fromIdx, idx);
                                    }
                                  }}
                                  style={{ 
                                    display: 'flex', 
                                    alignItems: 'center', 
                                    justifyContent: 'space-between', 
                                    backgroundColor: '#FFFBF7', 
                                    padding: '10px 14px', 
                                    borderRadius: '12px', 
                                    border: '1px solid #FED7AA', 
                                    boxShadow: '0 2px 6px rgba(251, 133, 0, 0.04)',
                                    cursor: 'grab'
                                  }}
                                >
                                  <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flex: 1, marginRight: '8px' }}>
                                    <span style={{ fontSize: '1.1rem', color: '#FB8500', cursor: 'grab', userSelect: 'none', fontWeight: 900 }}>⋮⋮</span>
                                    <span style={{ fontWeight: 900, color: '#FB8500', fontSize: '0.85rem' }}>✓</span>
                                    <input
                                      type="text"
                                      className="admin-search-input"
                                      style={{
                                        flex: 1,
                                        padding: '6px 10px',
                                        fontSize: '0.85rem',
                                        fontWeight: 700,
                                        border: '1px solid #FED7AA',
                                        borderRadius: '8px',
                                        backgroundColor: '#FFFFFF',
                                        color: '#0F172A'
                                      }}
                                      value={b}
                                      onChange={(e) => handleUpdateBenefitText('merchant', idx, e.target.value)}
                                      placeholder="Type feature text..."
                                    />
                                  </div>

                                  <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                                    {/* Move to Customer Side Button */}
                                    <button
                                      type="button"
                                      onClick={() => handleMoveBenefitSide('merchant', idx)}
                                      style={{
                                        padding: '4px 8px',
                                        backgroundColor: '#F0FDFA',
                                        border: '1px solid #99F6E4',
                                        color: '#0F766E',
                                        borderRadius: '6px',
                                        fontSize: '0.7rem',
                                        fontWeight: 800,
                                        cursor: 'pointer'
                                      }}
                                      title="Move feature to Customer & Suki section"
                                    >
                                      🤝 Move to Suki
                                    </button>

                                    {/* Up / Down */}
                                    <button
                                      type="button"
                                      disabled={idx === 0}
                                      onClick={() => handleReorderBenefit('merchant', idx, idx - 1)}
                                      style={{ background: idx === 0 ? '#F1F5F9' : '#FFF7ED', border: '1px solid #FED7AA', color: idx === 0 ? '#CBD5E1' : '#EA580C', width: '26px', height: '26px', borderRadius: '6px', fontWeight: 900, cursor: idx === 0 ? 'not-allowed' : 'pointer', fontSize: '0.75rem', display: 'flex', alignItems: 'center', justifyContent: 'center' }}
                                      title="Move Up"
                                    >
                                      ▲
                                    </button>
                                    <button
                                      type="button"
                                      disabled={idx === arr.length - 1}
                                      onClick={() => handleReorderBenefit('merchant', idx, idx + 1)}
                                      style={{ background: idx === arr.length - 1 ? '#F1F5F9' : '#FFF7ED', border: '1px solid #FED7AA', color: idx === arr.length - 1 ? '#CBD5E1' : '#EA580C', width: '26px', height: '26px', borderRadius: '6px', fontWeight: 900, cursor: idx === arr.length - 1 ? 'not-allowed' : 'pointer', fontSize: '0.75rem', display: 'flex', alignItems: 'center', justifyContent: 'center' }}
                                      title="Move Down"
                                    >
                                      ▼
                                    </button>

                                    {/* Delete */}
                                    <button
                                      type="button"
                                      onClick={() => handleRemoveBenefit('merchant', idx)}
                                      style={{ background: '#FEE2E2', border: 'none', color: '#EF4444', width: '26px', height: '26px', borderRadius: '50%', fontWeight: 900, cursor: 'pointer', fontSize: '0.8rem', display: 'flex', alignItems: 'center', justifyContent: 'center' }}
                                      title="Remove Feature"
                                    >
                                      ✕
                                    </button>
                                  </div>
                                </div>
                              ))
                            )}
                          </div>
                        </div>

                        {/* SUB-SECTION 2: 🤝 CUSTOMER & SUKI PARTNER FEATURES */}
                        <div style={{ backgroundColor: '#FFFFFF', padding: '16px', borderRadius: '18px', border: '1.5px solid #CCFBF1' }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '12px' }}>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                              <span style={{ fontSize: '1rem', fontWeight: 900, color: '#0F766E', textTransform: 'uppercase' }}>
                                🤝 Customer &amp; Suki Partner Features
                              </span>
                              <span style={{ fontSize: '0.72rem', fontWeight: 900, backgroundColor: '#F0FDFA', color: '#0D9488', padding: '2px 8px', borderRadius: '8px', border: '1px solid #99F6E4' }}>
                                {(editingTier.customer_benefits || []).length} items
                              </span>
                            </div>
                          </div>

                          {/* Quick Presets for Customer / Suki */}
                          <div style={{ marginBottom: '12px' }}>
                            <div style={{ fontSize: '0.68rem', color: '#115E59', fontWeight: 800, textTransform: 'uppercase', marginBottom: '6px' }}>
                              ⚡ Quick Add Suki Presets:
                            </div>
                            <div style={{ display: 'flex', gap: '6px', flexWrap: 'wrap' }}>
                              {[
                                'Suking Tindahan Partners: 15 Partners',
                                'Presyohan Store Limit: 15 Stores',
                                'Internet Search Quota: 15 Searches / day',
                                'Unlimited Suking Tindahan Partners',
                                'Unlimited Presyohan Stores',
                                'Unlimited Internet Search Quota'
                              ].map(preset => (
                                <button
                                  key={preset}
                                  type="button"
                                  onClick={() => handleAddBenefit('customer', preset)}
                                  style={{
                                    padding: '4px 10px',
                                    borderRadius: '8px',
                                    backgroundColor: '#F0FDFA',
                                    border: '1px solid #99F6E4',
                                    color: '#0F766E',
                                    fontWeight: 800,
                                    fontSize: '0.72rem',
                                    cursor: 'pointer'
                                  }}
                                >
                                  + {preset}
                                </button>
                              ))}
                            </div>
                          </div>

                          {/* Draggable Customer Benefits List */}
                          <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                            {(editingTier.customer_benefits || []).length === 0 ? (
                              <div style={{ padding: '12px', textAlign: 'center', color: '#94A3B8', fontSize: '0.8rem', fontStyle: 'italic' }}>
                                No custom customer/suki features yet. Uses default limits on mobile.
                              </div>
                            ) : (
                              (editingTier.customer_benefits || []).map((b, idx, arr) => (
                                <div 
                                  key={idx}
                                  draggable
                                  onDragStart={(e) => {
                                    e.dataTransfer.setData('text/plain', idx);
                                    e.currentTarget.style.opacity = '0.5';
                                  }}
                                  onDragEnd={(e) => {
                                    e.currentTarget.style.opacity = '1';
                                  }}
                                  onDragOver={(e) => e.preventDefault()}
                                  onDrop={(e) => {
                                    e.preventDefault();
                                    const fromIdx = parseInt(e.dataTransfer.getData('text/plain'), 10);
                                    if (!isNaN(fromIdx) && fromIdx !== idx) {
                                      handleReorderBenefit('customer', fromIdx, idx);
                                    }
                                  }}
                                  style={{ 
                                    display: 'flex', 
                                    alignItems: 'center', 
                                    justifyContent: 'space-between', 
                                    backgroundColor: '#F0FDFA', 
                                    padding: '10px 14px', 
                                    borderRadius: '12px', 
                                    border: '1px solid #99F6E4', 
                                    boxShadow: '0 2px 6px rgba(15, 118, 110, 0.04)',
                                    cursor: 'grab'
                                  }}
                                >
                                  <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flex: 1, marginRight: '8px' }}>
                                    <span style={{ fontSize: '1.1rem', color: '#00897B', cursor: 'grab', userSelect: 'none', fontWeight: 900 }}>⋮⋮</span>
                                    <span style={{ fontWeight: 900, color: '#00897B', fontSize: '0.85rem' }}>✓</span>
                                    <input
                                      type="text"
                                      className="admin-search-input"
                                      style={{
                                        flex: 1,
                                        padding: '6px 10px',
                                        fontSize: '0.85rem',
                                        fontWeight: 700,
                                        border: '1px solid #99F6E4',
                                        borderRadius: '8px',
                                        backgroundColor: '#FFFFFF',
                                        color: '#0F172A'
                                      }}
                                      value={b}
                                      onChange={(e) => handleUpdateBenefitText('customer', idx, e.target.value)}
                                      placeholder="Type suki feature text..."
                                    />
                                  </div>

                                  <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                                    {/* Move to Merchant Side Button */}
                                    <button
                                      type="button"
                                      onClick={() => handleMoveBenefitSide('customer', idx)}
                                      style={{
                                        padding: '4px 8px',
                                        backgroundColor: '#FFF7ED',
                                        border: '1px solid #FDBA74',
                                        color: '#C2410C',
                                        borderRadius: '6px',
                                        fontSize: '0.7rem',
                                        fontWeight: 800,
                                        cursor: 'pointer'
                                      }}
                                      title="Move feature to Store & Merchant section"
                                    >
                                      🏬 Move to Merchant
                                    </button>

                                    {/* Up / Down */}
                                    <button
                                      type="button"
                                      disabled={idx === 0}
                                      onClick={() => handleReorderBenefit('customer', idx, idx - 1)}
                                      style={{ background: idx === 0 ? '#F1F5F9' : '#E0F2FE', border: '1px solid #99F6E4', color: idx === 0 ? '#CBD5E1' : '#0F766E', width: '26px', height: '26px', borderRadius: '6px', fontWeight: 900, cursor: idx === 0 ? 'not-allowed' : 'pointer', fontSize: '0.75rem', display: 'flex', alignItems: 'center', justifyContent: 'center' }}
                                      title="Move Up"
                                    >
                                      ▲
                                    </button>
                                    <button
                                      type="button"
                                      disabled={idx === arr.length - 1}
                                      onClick={() => handleReorderBenefit('customer', idx, idx + 1)}
                                      style={{ background: idx === arr.length - 1 ? '#F1F5F9' : '#E0F2FE', border: '1px solid #99F6E4', color: idx === arr.length - 1 ? '#CBD5E1' : '#0F766E', width: '26px', height: '26px', borderRadius: '6px', fontWeight: 900, cursor: idx === arr.length - 1 ? 'not-allowed' : 'pointer', fontSize: '0.75rem', display: 'flex', alignItems: 'center', justifyContent: 'center' }}
                                      title="Move Down"
                                    >
                                      ▼
                                    </button>

                                    {/* Delete */}
                                    <button
                                      type="button"
                                      onClick={() => handleRemoveBenefit('customer', idx)}
                                      style={{ background: '#FEE2E2', border: 'none', color: '#EF4444', width: '26px', height: '26px', borderRadius: '50%', fontWeight: 900, cursor: 'pointer', fontSize: '0.8rem', display: 'flex', alignItems: 'center', justifyContent: 'center' }}
                                      title="Remove Feature"
                                    >
                                      ✕
                                    </button>
                                  </div>
                                </div>
                              ))
                            )}
                          </div>
                        </div>
                      </div>

                    </form>
                  </div>

                  {/* Right Column: Sticky Live Mobile App Screen Preview (Clean 3 Cards Only) */}
                  <div style={{
                    width: '375px',
                    backgroundColor: '#F8FAFC',
                    padding: '24px 18px',
                    borderLeft: '1.5px solid #E2E8F0',
                    display: 'flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    justify: 'flex-start',
                    overflowY: 'auto'
                  }}>
                    <div style={{ fontSize: '0.8rem', fontWeight: 900, color: '#FB8500', textTransform: 'uppercase', letterSpacing: '0.5px', marginBottom: '14px', display: 'flex', alignItems: 'center', gap: '6px' }}>
                      <span>⚡ Real-Time Mobile Card Preview</span>
                    </div>
                    {renderMobileAppPreview(tiers, editingTier)}
                  </div>
                </div>

                {/* Modal Footer Actions */}
                <div style={{
                  padding: '18px 28px',
                  borderTop: '1px solid #E2E8F0',
                  display: 'flex',
                  justify: 'space-between',
                  alignItems: 'center',
                  backgroundColor: '#FFFFFF'
                }}>
                  <div style={{ fontSize: '0.8rem', color: '#64748B', fontWeight: 600 }}>
                    Changes apply immediately to Supabase database &amp; synced across web/mobile apps.
                  </div>

                  <div style={{ display: 'flex', gap: '12px' }}>
                    <button
                      type="button"
                      className="admin-btn-action"
                      style={{ backgroundColor: '#F1F5F9', color: '#475569', padding: '12px 24px', borderRadius: '14px', fontWeight: 700, border: 'none', cursor: 'pointer' }}
                      onClick={() => setEditingTier(null)}
                    >
                      Cancel
                    </button>
                    <button
                      type="submit"
                      form="tierEditForm"
                      className="admin-btn-action"
                      style={{ backgroundColor: '#FB8500', color: '#FFFFFF', padding: '12px 32px', borderRadius: '14px', fontWeight: 900, border: 'none', cursor: 'pointer', boxShadow: '0 4px 16px rgba(251, 133, 0, 0.35)', fontSize: '0.95rem' }}
                      disabled={mutating}
                    >
                      {mutating ? 'Saving Settings...' : '💾 Save Plan Changes & Publish to Mobile'}
                    </button>
                  </div>
                </div>
              </div>
            </div>
          )}
        </div>
      )}

      {/* TAB 2: MANUAL TIER OVERRIDES */}
      {subTab === 'overrides' && (() => {
        // Compute metrics
        const now = new Date();
        const vipCount = users.filter(u => isVipTierId(u.subscription_tier)).length;
        const proCount = users.filter(u => (u.subscription_tier || '').toLowerCase() === 'pro').length;
        const activeTrialsCount = users.filter(u => {
          const tier = (u.subscription_tier || 'free').toLowerCase();
          if (tier === 'free') return false;
          if (!u.subscription_expires_at) return false;
          return new Date(u.subscription_expires_at) > now;
        }).length;
        const lifetimeCount = users.filter(u => {
          const tier = (u.subscription_tier || 'free').toLowerCase();
          return tier !== 'free' && !u.subscription_expires_at;
        }).length;
        const freeCount = users.filter(u => (u.subscription_tier || 'free').toLowerCase() === 'free').length;

        // Quick 1-click override helper
        const handleQuickGrant = async (targetUser, newTier, durationDays) => {
          setOverrideActionLoading(targetUser.id);
          try {
            let expiresAt = null;
            if (durationDays !== null && durationDays > 0) {
              const d = new Date(Date.now() + durationDays * 24 * 60 * 60 * 1000);
              expiresAt = d.toISOString();
            }

            let rpcSuccess = false;
            try {
              const { error: rpcErr } = await supabase.rpc('override_subscription_tier', {
                target_user_id: targetUser.id,
                new_tier: newTier,
                expires_at: expiresAt
              });
              if (!rpcErr) rpcSuccess = true;
            } catch (err) {
              console.warn('RPC quick grant error:', err);
            }

            if (!rpcSuccess) {
              await supabase
                .from('app_users')
                .update({
                  subscription_tier: newTier,
                  subscription_expires_at: expiresAt
                })
                .eq('id', targetUser.id);

              const userStoreIds = storeMembers
                .filter(sm => sm.user_id === targetUser.id)
                .map(sm => sm.store_id);

              if (userStoreIds.length > 0) {
                await supabase
                  .from('stores')
                  .update({
                    subscription_tier: newTier,
                    subscription_expires_at: expiresAt,
                    updated_at: new Date().toISOString()
                  })
                  .in('id', userStoreIds);
              }
            }

            // Update local state
            setUsers(prev => prev.map(u => u.id === targetUser.id ? { ...u, subscription_tier: newTier, subscription_expires_at: expiresAt } : u));
          } catch (err) {
            console.error('Failed quick grant:', err);
            alert('Failed to apply quick override: ' + err.message);
          } finally {
            setOverrideActionLoading(null);
          }
        };

        // Filter users
        const filteredOverrideUsers = users.filter(u => {
          const matchesSearch =
            (u.name || '').toLowerCase().includes(searchQuery.toLowerCase()) ||
            (u.email || '').toLowerCase().includes(searchQuery.toLowerCase());

          const tier = (u.subscription_tier || 'free').toLowerCase();
          const exp = u.subscription_expires_at ? new Date(u.subscription_expires_at) : null;
          const isExpired = exp && exp < now;

          let matchesTier = true;
          if (tierFilter === 'vip_all') matchesTier = isVipTierId(tier);
          else if (tierFilter === 'vip') matchesTier = tier === 'vip';
          else if (tierFilter === 'vip_multi') matchesTier = tier === 'vip_multi';
          else if (tierFilter === 'vip_chain') matchesTier = tier === 'vip_chain';
          else if (tierFilter === 'pro') matchesTier = tier === 'pro';
          else if (tierFilter === 'free') matchesTier = tier === 'free';
          else if (tierFilter === 'lifetime') matchesTier = tier !== 'free' && !exp;
          else if (tierFilter === 'active_override') matchesTier = tier !== 'free' && (!exp || exp >= now);
          else if (tierFilter === 'expired') matchesTier = isExpired;

          return matchesSearch && matchesTier;
        });

        return (
          <div>
            {/* Header Banner */}
            <div style={{
              backgroundColor: '#FFFFFF',
              border: '1px solid rgba(0, 0, 0, 0.05)',
              borderRadius: '20px',
              padding: '22px 28px',
              marginBottom: '24px',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              boxShadow: '0 4px 20px -4px rgba(0,0,0,0.03)'
            }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '16px' }}>
                <div style={{
                  width: '48px',
                  height: '48px',
                  borderRadius: '14px',
                  backgroundColor: 'rgba(255, 140, 0, 0.1)',
                  color: '#FF8C00',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center'
                }}>
                  <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
                    <polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2" />
                  </svg>
                </div>
                <div>
                  <div style={{ fontWeight: 800, color: '#0F172A', fontSize: '1.1rem' }}>
                    User Subscription Override Console
                  </div>
                  <div style={{ color: '#64748B', fontSize: '0.85rem', marginTop: '2px' }}>
                    Grant custom VIP or PRO access, 7-day trials, lifetime passes, or revert plans instantly.
                  </div>
                </div>
              </div>
            </div>

            {/* Metrics Overview Cards */}
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))', gap: '16px', marginBottom: '24px' }}>
              <div style={{ backgroundColor: '#FFFFFF', border: '1px solid #E2E8F0', borderRadius: '16px', padding: '18px 20px', display: 'flex', flexDirection: 'column', gap: '6px' }}>
                <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#EA580C', textTransform: 'uppercase', letterSpacing: '0.5px' }}>VIP Subscribers</div>
                <div style={{ fontSize: '1.6rem', fontWeight: 800, color: '#0F172A' }}>{vipCount}</div>
                <div style={{ fontSize: '0.75rem', color: '#64748B' }}>Accounts with VIP access</div>
              </div>

              <div style={{ backgroundColor: '#FFFFFF', border: '1px solid #E2E8F0', borderRadius: '16px', padding: '18px 20px', display: 'flex', flexDirection: 'column', gap: '6px' }}>
                <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#0891B2', textTransform: 'uppercase', letterSpacing: '0.5px' }}>PRO Subscribers</div>
                <div style={{ fontSize: '1.6rem', fontWeight: 800, color: '#0F172A' }}>{proCount}</div>
                <div style={{ fontSize: '0.75rem', color: '#64748B' }}>Accounts with PRO access</div>
              </div>

              <div style={{ backgroundColor: '#FFFFFF', border: '1px solid #E2E8F0', borderRadius: '16px', padding: '18px 20px', display: 'flex', flexDirection: 'column', gap: '6px' }}>
                <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#10B981', textTransform: 'uppercase', letterSpacing: '0.5px' }}>Lifetime Passes</div>
                <div style={{ fontSize: '1.6rem', fontWeight: 800, color: '#0F172A' }}>{lifetimeCount}</div>
                <div style={{ fontSize: '0.75rem', color: '#64748B' }}>Permanent no-expiry overrides</div>
              </div>

              <div style={{ backgroundColor: '#FFFFFF', border: '1px solid #E2E8F0', borderRadius: '16px', padding: '18px 20px', display: 'flex', flexDirection: 'column', gap: '6px' }}>
                <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#D97706', textTransform: 'uppercase', letterSpacing: '0.5px' }}>Active Trials / Days</div>
                <div style={{ fontSize: '1.6rem', fontWeight: 800, color: '#0F172A' }}>{activeTrialsCount}</div>
                <div style={{ fontSize: '0.75rem', color: '#64748B' }}>Time-bound active passes</div>
              </div>

              <div style={{ backgroundColor: '#FFFFFF', border: '1px solid #E2E8F0', borderRadius: '16px', padding: '18px 20px', display: 'flex', flexDirection: 'column', gap: '6px' }}>
                <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#64748B', textTransform: 'uppercase', letterSpacing: '0.5px' }}>Free Users</div>
                <div style={{ fontSize: '1.6rem', fontWeight: 800, color: '#0F172A' }}>{freeCount}</div>
                <div style={{ fontSize: '0.75rem', color: '#64748B' }}>Standard quota tier</div>
              </div>
            </div>

            {/* Filter and Search Bar */}
            <div className="admin-table-controls">
              <div className="admin-search-wrapper">
                <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" stroke="currentColor">
                  <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2.2} d="M21 21l-6-6m2-5a7 7 0 11-14 0 7 7 0 0114 0z" />
                </svg>
                <input
                  type="text"
                  className="admin-search-input"
                  placeholder="Search accounts to override by name or email..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                />
              </div>

              <div style={{ display: 'flex', gap: '12px' }}>
                <select
                  className="admin-select"
                  value={tierFilter}
                  onChange={(e) => setTierFilter(e.target.value)}
                >
                  <option value="all">All Plans &amp; Tiers</option>
                  <option value="vip_all">All VIP Plans (POS)</option>
                  <option value="vip">VIP Single</option>
                  <option value="vip_multi">VIP Multi</option>
                  <option value="vip_chain">VIP Chain</option>
                  <option value="pro">PRO Tier</option>
                  <option value="free">Free Tier</option>
                  <option value="lifetime">Lifetime Access</option>
                  <option value="active_override">Active Paid / Trials</option>
                  <option value="expired">Expired Overrides</option>
                </select>
              </div>
            </div>

            {/* User Override Accounts Table */}
            <div className="admin-table-container">
              <table className="admin-table">
                <thead>
                  <tr>
                    <th>Account Holder</th>
                    <th>Current Plan</th>
                    <th>Access Validity</th>
                    <th>Stores Owned</th>
                    <th>Override Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredOverrideUsers.map((targetUser) => {
                    const tier = (targetUser.subscription_tier || 'free').toLowerCase();
                    const exp = targetUser.subscription_expires_at ? new Date(targetUser.subscription_expires_at) : null;
                    const isExpired = exp && exp < now;
                    const userStoreMembers = storeMembers.filter(sm => sm.user_id === targetUser.id);
                    const ownedStores = userStoreMembers.filter(sm => sm.role === 'owner');
                    const displayStores = ownedStores.length > 0 ? ownedStores : userStoreMembers;
                    const storeCount = displayStores.length;
                    const storeNames = displayStores
                      .map(sm => sm.stores?.name ? `${sm.stores.name}${sm.stores.branch ? ` (${sm.stores.branch})` : ''}` : null)
                      .filter(Boolean);
                    const upgradedPosCount = ownedStores.filter(sm => sm.stores?.is_pos_upgraded).length;
                    const tierObj = tiers.find(t => t.tier_id === tier);
                    const tierPosCap = Number(tierObj?.max_pos_stores ?? 0);

                    let validityText = 'Standard Ongoing Access';
                    if (tier !== 'free') {
                      if (!exp) {
                        validityText = 'Lifetime Access (No Expiry)';
                      } else if (isExpired) {
                        validityText = `Expired on ${exp.toLocaleDateString()}`;
                      } else {
                        const diffHours = Math.round((exp - now) / (1000 * 60 * 60));
                        const diffDays = Math.ceil(diffHours / 24);
                        validityText = diffHours < 24 ? `Expires in ${diffHours}h` : `Expires in ${diffDays}d (${exp.toLocaleDateString()})`;
                      }
                    }

                    return (
                      <tr key={targetUser.id}>
                        <td>
                          <div className="admin-table-user">
                            <div
                              className="admin-table-avatar"
                              style={{
                                backgroundImage: targetUser.avatar_url ? `url(${targetUser.avatar_url})` : 'none',
                                backgroundSize: 'cover',
                                backgroundPosition: 'center',
                                color: targetUser.avatar_url ? 'transparent' : '#ff8c00',
                                backgroundColor: targetUser.avatar_url ? 'transparent' : 'rgba(255, 140, 0, 0.08)'
                              }}
                            >
                              {!targetUser.avatar_url && (targetUser.name || targetUser.email || 'U').slice(0, 2).toUpperCase()}
                            </div>
                            <div className="admin-table-user-info">
                              <span className="admin-table-user-name">{targetUser.name || 'Anonymous User'}</span>
                              <span className="admin-table-user-email">{targetUser.email}</span>
                            </div>
                          </div>
                        </td>

                        <td>
                          <span
                            style={{
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '6px',
                              padding: '4px 10px',
                              borderRadius: '20px',
                              fontSize: '0.76rem',
                              fontWeight: 800,
                              backgroundColor:
                                isVipTierId(tier)
                                  ? 'rgba(0, 137, 123, 0.12)'
                                  : tier === 'pro'
                                  ? 'rgba(251, 133, 0, 0.12)'
                                  : 'rgba(100, 116, 139, 0.08)',
                              color:
                                isExpired
                                  ? '#DC2626'
                                  : isVipTierId(tier)
                                  ? '#0F766E'
                                  : tier === 'pro'
                                  ? '#EA580C'
                                  : '#475569',
                              border:
                                isExpired
                                  ? '1px solid rgba(239, 68, 68, 0.2)'
                                  : isVipTierId(tier)
                                  ? '1px solid rgba(0, 137, 123, 0.3)'
                                  : tier === 'pro'
                                  ? '1px solid rgba(251, 133, 0, 0.25)'
                                  : '1px solid rgba(100, 116, 139, 0.15)'
                            }}
                          >
                            {getTierTagLabel(tier)}
                            {isExpired && ' (EXPIRED)'}
                          </span>
                        </td>

                        <td>
                          <span style={{ fontSize: '0.82rem', color: isExpired ? '#DC2626' : '#475569', fontWeight: 600 }}>
                            {validityText}
                          </span>
                        </td>

                        <td>
                          {storeCount > 0 ? (
                            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-start', gap: '2px' }}>
                              <span style={{ fontSize: '0.85rem', fontWeight: 700, color: '#0F172A' }}>
                                {storeCount} {storeCount === 1 ? 'Store' : 'Stores'}
                                {tierPosCap > 0 && (
                                  <span style={{ marginLeft: '6px', fontSize: '0.7rem', fontWeight: 800, color: '#0F766E', backgroundColor: '#CCFBF1', padding: '1px 6px', borderRadius: '6px' }}>
                                    POS: {upgradedPosCount}/{tierPosCap >= 999999 ? '∞' : tierPosCap}
                                  </span>
                                )}
                              </span>
                              {storeNames.length > 0 && (
                                <span 
                                  style={{ fontSize: '0.74rem', color: '#64748B', maxWidth: '170px', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}
                                  title={storeNames.join(', ')}
                                >
                                  {storeNames.join(', ')}
                                </span>
                              )}
                            </div>
                          ) : (
                            <span style={{ fontSize: '0.82rem', color: '#94A3B8' }}>0 Stores</span>
                          )}
                        </td>

                        <td>
                          <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap' }}>
                            {/* Detailed Custom Override Modal Button */}
                            <button
                              type="button"
                              className="admin-btn-action"
                              style={{
                                backgroundColor: '#FFF7ED',
                                color: '#EA580C',
                                borderColor: '#FED7AA',
                                fontWeight: 700,
                                display: 'inline-flex',
                                alignItems: 'center',
                                gap: '4px'
                              }}
                              onClick={() => {
                                setSelectedUserForOverride(targetUser);
                                setIsOverrideModalOpen(true);
                              }}
                              title="Open full subscription override configuration"
                            >
                              <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
                                <polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2" />
                              </svg>
                              Custom Override...
                            </button>

                            {/* 1-Click Quick: Grant 7-Day PRO */}
                            <button
                              type="button"
                              className="admin-btn-action"
                              style={{
                                backgroundColor: '#F0FDFA',
                                color: '#0891B2',
                                borderColor: '#A5F3FC',
                                fontWeight: 700,
                                fontSize: '0.76rem'
                              }}
                              disabled={overrideActionLoading === targetUser.id}
                              onClick={() => handleQuickGrant(targetUser, 'pro', 7)}
                              title="Grant 7 days of PRO tier immediately"
                            >
                              {overrideActionLoading === targetUser.id ? 'Applying...' : '+ 7d PRO'}
                            </button>

                            {/* 1-Click Quick: Grant Lifetime VIP */}
                            <button
                              type="button"
                              className="admin-btn-action"
                              style={{
                                backgroundColor: '#FEF3C7',
                                color: '#B45309',
                                borderColor: '#FDE68A',
                                fontWeight: 800,
                                fontSize: '0.76rem'
                              }}
                              disabled={overrideActionLoading === targetUser.id}
                              onClick={() => handleQuickGrant(targetUser, 'vip', null)}
                              title="Grant Lifetime VIP tier immediately"
                            >
                              {overrideActionLoading === targetUser.id ? 'Applying...' : 'Lifetime VIP'}
                            </button>

                            {/* Reset to Free */}
                            {tier !== 'free' && (
                              <button
                                type="button"
                                className="admin-btn-action"
                                style={{
                                  backgroundColor: '#F8FAFC',
                                  color: '#64748B',
                                  borderColor: '#E2E8F0',
                                  fontWeight: 600,
                                  fontSize: '0.76rem'
                                }}
                                disabled={overrideActionLoading === targetUser.id}
                                onClick={() => handleQuickGrant(targetUser, 'free', null)}
                                title="Reset user back to Free tier"
                              >
                                Reset Free
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                    );
                  })}

                  {filteredOverrideUsers.length === 0 && (
                    <tr>
                      <td colSpan="5" style={{ textAlign: 'center', color: '#94a3b8', padding: '36px' }}>
                        No user accounts found matching your search.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>

            {/* Modal instance */}
            <SubscriptionOverrideModal
              user={selectedUserForOverride}
              tiers={tiers}
              isOpen={isOverrideModalOpen}
              onClose={() => {
                setIsOverrideModalOpen(false);
                setSelectedUserForOverride(null);
              }}
              onSuccess={(updatedUser) => {
                setUsers(prev => prev.map(u => u.id === updatedUser.id ? { ...u, ...updatedUser } : u));
              }}
            />
          </div>
        );
      })()}
    </div>
  );
}

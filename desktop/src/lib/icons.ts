import {
  Baby, BookOpen, Briefcase, BriefcaseBusiness, BriefcaseMedical, Building2, Bus, Cake, Calculator, Camera, Car, CarTaxiFront, Clapperboard, Coffee, Computer,
  CreditCard, Dices, Drama, Droplet, Dumbbell, EvCharger, Euro, Bike, FlaskConical, Flower, Flower2, Fuel, Gamepad2, Gem, Gift, Goal, GraduationCap, Hamburger,
  Hammer, HandHeart, Handbag, Headphones, Hospital, Hotel, House, IceCreamCone, Luggage, Martini, MoonStar, Motorbike, Mountain, Music, PartyPopper, PawPrint,
  Banknote, PiggyBank, Pill, Plane, ReceiptText, Refrigerator, Scissors, Ship, Shirt, ShoppingBag, ShoppingCart, Smartphone, Smile, Sofa, SprayCan, SquareParking,
  Landmark, Store, Tag, TrainFront, TreePalm, Trees, TrendingUp, Wallet, Users, Utensils, Volleyball, WashingMachine, WavesLadder, Wifi, Wine, Zap, HeartPulse,
  type LucideIcon,
} from 'lucide-react'

/** The icon keys a category can have, in the phone's order, as this library draws them. */
export const categoryIcons: Record<string, LucideIcon> = {
  home: House, apartment: Building2, weekend: Sofa, kitchen: Refrigerator, build: Hammer, cleaning_services: SprayCan, local_laundry_service: WashingMachine,
  restaurant: Utensils, fastfood: Hamburger, local_cafe: Coffee, local_bar: Martini, liquor: Wine, cake: Cake, icecream: IceCreamCone,
  directions_car: Car, train: TrainFront, directions_bus: Bus, local_taxi: CarTaxiFront, two_wheeler: Motorbike, directions_bike: Bike, directions_boat: Ship,
  flight: Plane, local_gas_station: Fuel, ev_station: EvCharger, local_parking: SquareParking,
  shopping_cart: ShoppingCart, shopping_bag: ShoppingBag, local_mall: Handbag, storefront: Store, checkroom: Shirt, diamond: Gem,
  local_hospital: Hospital, medical_services: BriefcaseMedical, local_pharmacy: Pill, fitness_center: Dumbbell, spa: Flower2, self_improvement: HeartPulse,
  sports_esports: Gamepad2, movie: Clapperboard, music_note: Music, theater_comedy: Drama, nightlife: MoonStar, casino: Dices, sports_soccer: Goal,
  sports_basketball: Volleyball, hiking: Mountain, pool: WavesLadder, park: Trees, beach_access: TreePalm, hotel: Hotel, luggage: Luggage,
  phone_android: Smartphone, computer: Computer, headphones: Headphones, camera_alt: Camera, wifi: Wifi,
  school: GraduationCap, menu_book: BookOpen, science: FlaskConical, calculate: Calculator, work: BriefcaseBusiness, business_center: Briefcase,
  payments: Banknote, savings: PiggyBank, euro: Euro, receipt: ReceiptText,
  face: Smile, content_cut: Scissors, child_care: Baby, pets: PawPrint, group: Users, volunteer_activism: HandHeart, card_giftcard: Gift,
  celebration: PartyPopper, local_florist: Flower, bolt: Zap, water_drop: Droplet,
}

/** Keys no longer offered that old categories may still have. */
const olderIcons: Record<string, LucideIcon> = { credit_card: CreditCard, wine_bar: Wine }

export const iconOf = (key: string | null | undefined): LucideIcon => categoryIcons[key ?? ''] ?? olderIcons[key ?? ''] ?? Tag

/** A goal's own, or a piggy bank while it has none. */
export const goalIconOf = (key: string | null | undefined): LucideIcon => (key ? iconOf(key) : PiggyBank)

/** The same for accounts. */
export const accountIcons: Record<string, LucideIcon> = {
  account_balance: Landmark, payments: Banknote, savings: PiggyBank, trending_up: TrendingUp, credit_card: CreditCard, wallet: Wallet, business: Building2, receipt_long: ReceiptText,
}

export const accountIconOf = (key: string | null | undefined): LucideIcon => accountIcons[key ?? ''] ?? Landmark

/** The colours anything can be given, as on the phone. */
export const entityColors = [
  '#B5614A', '#A5483F', '#C98553', '#B38535', '#A67C2E', '#958630', '#858A3A', '#66854B', '#6E9A80', '#2F6B4F', '#2E6A67', '#3E8588',
  '#2F6F85', '#4F86A8', '#4E6FA3', '#6E7FB3', '#34496E', '#5B5A9E', '#8574B3', '#7A4F7A', '#B0647C', '#8C7B6D', '#7A5A48', '#5A5F63',
]

/** A person's own colour, or the one the phone gives to who has none. */
export const personColor = ({ id, color }: { id: string; color: string | null }) => {
  if (color) return color
  let hash = 0
  for (let at = 0; at < id.length; at++) hash = (Math.imul(31, hash) + id.charCodeAt(at)) | 0
  return entityColors[((hash % entityColors.length) + entityColors.length) % entityColors.length]
}

/** A colour for a new one: the first that none of [others] has. */
export const freeColor = (others: { color: string | null }[]) => entityColors.find((free) => !others.some(({ color }) => color === free)) ?? entityColors[0]

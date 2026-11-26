import { MessageSquare, Heart, Newspaper, Menu } from 'lucide-react'

export type MainTab = 'chat' | 'couple' | 'feed' | 'menu'

interface BottomNavProps {
  activeTab: MainTab
  onSelect: (tab: MainTab) => void
}

const TABS: Array<{
  id: MainTab
  label: string
  icon: typeof MessageSquare
  color: string
}> = [
  { id: 'chat', label: 'Chat', icon: MessageSquare, color: 'text-indigo-400' },
  { id: 'couple', label: 'Tình yêu', icon: Heart, color: 'text-rose-400' },
  { id: 'feed', label: 'Bảng tin', icon: Newspaper, color: 'text-blue-400' },
  { id: 'menu', label: 'Menu', icon: Menu, color: 'text-violet-400' },
]

export function BottomNav({ activeTab, onSelect }: BottomNavProps) {
  return (
    <nav
      aria-label="Điều hướng chính"
      className="h-16 shrink-0 border-t border-slate-800 bg-slate-900/95 grid grid-cols-4 px-2 safe-area-pb"
    >
      {TABS.map((tab) => {
        const IconComponent = tab.icon
        const isActive = activeTab === tab.id
        return (
          <button
            key={tab.id}
            type="button"
            onClick={() => onSelect(tab.id)}
            className={`flex flex-col items-center justify-center gap-1 min-h-[48px] py-1 transition-all ${
              isActive
                ? `${tab.color} scale-105`
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            <IconComponent
              className={`w-5 h-5 transition-transform ${
                isActive ? 'stroke-[2.5px]' : 'stroke-[1.8px]'
              }`}
            />
            <span className="text-[11px] font-medium leading-none">{tab.label}</span>
          </button>
        )
      })}
    </nav>
  )
}
